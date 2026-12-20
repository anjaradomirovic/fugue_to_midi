package fugue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Semantic analysis. Builds the symbol table and checks the rules the grammar cannot express.
 *
 * Every name is of one of two kinds (this is the "type" of a name):
 *   - a voice, declared in the header (voices soprano, alto;)
 *   - a melody, defined with a name (subject = C4/4 D4/4;)
 * Throws IllegalArgumentException on the first error.
 */
public final class SemanticAnalyzer {
    private static final List<Integer> BEAT_UNITS = List.of(1, 2, 4, 8, 16);

    private final Ast.Fugue fugue;
    private final Set<String> voices = new HashSet<>();                  // symbol table: voices
    private final Map<String, Melody> melodies = new LinkedHashMap<>();  // symbol table: melodies
    private int barLength;                                               // in sixteenth notes

    private SemanticAnalyzer(Ast.Fugue fugue) {
        this.fugue = fugue;
    }

    /** Checks the program and returns all defined melodies by name. */
    public static Map<String, Melody> analyze(Ast.Fugue fugue) {
        return new SemanticAnalyzer(fugue).run();
    }

    private Map<String, Melody> run() {
        checkHeader();
        defineMelodies();
        checkExposition();
        return Collections.unmodifiableMap(melodies);
    }

    private void checkHeader() {
        Ast.Header header = fugue.header();
        int beats = Integer.parseInt(header.beats().lexeme());
        int beatUnit = Integer.parseInt(header.beatUnit().lexeme());
        int tempo = Integer.parseInt(header.tempo().lexeme());

        if (beats < 1 || beats > 32) {
            throw error(header.beats(), "the number of beats must be between 1 and 32");
        }
        if (!BEAT_UNITS.contains(beatUnit)) {
            throw error(header.beatUnit(), "the beat unit must be 1, 2, 4, 8 or 16");
        }
        if (tempo < 20 || tempo > 400) {
            throw error(header.tempo(), "the tempo must be between 20 and 400");
        }
        if (header.voices().size() < 2) {
            throw error(header.voices().get(0), "a fugue needs at least 2 voices");
        }
        if (header.voices().size() > 8) {
            throw error(header.voices().get(8), "at most 8 voices are supported");
        }
        for (Token voice : header.voices()) {
            if (!voices.add(voice.lexeme())) {
                throw error(voice, "voice '" + voice.lexeme() + "' is declared twice");
            }
        }
        barLength = beats * 16 / beatUnit;
    }

    private void defineMelodies() {
        for (Ast.Definition definition : fugue.definitions()) {
            Token name = definition.name();
            if (voices.contains(name.lexeme())) {
                throw error(name, "'" + name.lexeme() + "' is already declared as a voice");
            }
            if (melodies.containsKey(name.lexeme())) {
                throw error(name, "'" + name.lexeme() + "' is already defined");
            }
            List<Melody.Note> notes = new ArrayList<>();
            for (Token token : definition.notes()) {
                Melody.Note note = Melody.decode(token);
                if (!note.isRest() && !Melody.inMidiRange(note.pitch())) {
                    throw error(token, "note " + token.lexeme() + " is outside the MIDI range 0-127");
                }
                notes.add(note);
            }
            melodies.put(name.lexeme(), new Melody(notes));
        }
    }

    private void checkExposition() {
        Set<String> used = new HashSet<>();
        boolean firstMaterial = true;

        for (Ast.Entry entry : fugue.exposition()) {
            Token voice = entry.voice();
            String name = voice.lexeme();
            if (!voices.contains(name)) {
                throw error(voice, melodies.containsKey(name)
                        ? "'" + name + "' is a melody, not a voice"
                        : "unknown voice '" + name + "'");
            }
            if (!used.add(name)) {
                throw error(voice, "voice '" + name + "' appears more than once in the exposition");
            }
            for (Ast.Material material : entry.materials()) {
                Melody melody = evaluate(material, melodies);
                if (firstMaterial) {                       // the very first material is the subject
                    firstMaterial = false;
                    if (melody.duration() % barLength != 0) {
                        throw error(tokenOf(material), "the subject lasts " + melody.duration()
                                + " sixteenths, which is not a whole number of bars (a bar has "
                                + barLength + ")");
                    }
                }
            }
        }

        if (fugue.exposition().size() != voices.size()) {
            throw error(fugue.exposition().get(0).voice(), "the exposition needs one entry per voice: expected "
                    + voices.size() + ", found " + fugue.exposition().size());
        }
    }

    /**
     * Computes the melody that a material stands for, checking that every note stays
     * in the MIDI range. Also used later by code generation.
     */
    public static Melody evaluate(Ast.Material material, Map<String, Melody> melodies) {
        if (material instanceof Ast.Ref ref) {
            Melody melody = melodies.get(ref.name().lexeme());
            if (melody == null) {
                throw error(ref.name(), "'" + ref.name().lexeme() + "' is not a defined melody");
            }
            return melody;
        }
        if (material instanceof Ast.Answer answer) {
            return checked(answer.keyword(), evaluate(answer.source(), melodies).transposed(7));
        }
        if (material instanceof Ast.Transpose transpose) {
            return checked(transpose.keyword(),
                    evaluate(transpose.source(), melodies).transposed(transpose.semitones()));
        }
        if (material instanceof Ast.Invert invert) {
            return checked(invert.keyword(), evaluate(invert.source(), melodies).inverted());
        }
        if (material instanceof Ast.Retrograde retrograde) {
            return checked(retrograde.keyword(), evaluate(retrograde.source(), melodies).reversed());
        }
        if (material instanceof Ast.Augment augment) {
            return evaluate(augment.source(), melodies).augmented();
        }
        if (material instanceof Ast.Diminish diminish) {
            Melody source = evaluate(diminish.source(), melodies);
            if (!source.canBeDiminished()) {
                throw error(diminish.keyword(), "'diminish' needs every duration to be at least an eighth note "
                        + "(a sixteenth note cannot be halved)");
            }
            return source.diminished();
        }
        throw new IllegalStateException("Unknown material: " + material);
    }

    private static Melody checked(Token keyword, Melody melody) {
        if (!melody.fitsMidiRange()) {
            throw error(keyword, "'" + keyword.lexeme() + "' moves a note outside the MIDI range 0-127");
        }
        return melody;
    }

    private static Token tokenOf(Ast.Material material) {
        if (material instanceof Ast.Ref ref) return ref.name();
        if (material instanceof Ast.Answer answer) return answer.keyword();
        if (material instanceof Ast.Transpose transpose) return transpose.keyword();
        if (material instanceof Ast.Invert invert) return invert.keyword();
        if (material instanceof Ast.Augment augment) return augment.keyword();
        if (material instanceof Ast.Diminish diminish) return diminish.keyword();
        return ((Ast.Retrograde) material).keyword();
    }

    private static IllegalArgumentException error(Token token, String message) {
        return new IllegalArgumentException("Semantic error " + token.line() + ":"
                + token.column() + " at '" + token.lexeme() + "': " + message);
    }
}