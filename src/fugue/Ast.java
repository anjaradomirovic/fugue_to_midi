package fugue;

import java.util.List;

/** AST nodes of the fugue language, plus a function that prints the tree. */
public final class Ast {
    private Ast() {}

    /** The whole program. */
    public record Fugue(String title, Header header, List<Definition> definitions, List<Entry> exposition) {
        public Fugue {
            definitions = List.copyOf(definitions);
            exposition = List.copyOf(exposition);
        }
    }

    /** key C major; time 4/4; tempo 90; voices soprano, alto, bass; */
    public record Header(Token tonic, Token mode, Token beats, Token beatUnit,
                         Token tempo, List<Token> voices) {
        public Header { voices = List.copyOf(voices); }
    }

    /** subject = C4/4 D4/4 E4/4; (the notes stay tokens, a later phase decodes them) */
    public record Definition(Token name, List<Token> notes) {
        public Definition { notes = List.copyOf(notes); }
    }

    /** alto : subject, countersubject; (a voice plays its materials one after another) */
    public record Entry(Token voice, List<Material> materials) {
        public Entry { materials = List.copyOf(materials); }
    }

    /** Something that evaluates to a melody. */
    public sealed interface Material permits Ref, Answer, Transpose, Invert, Retrograde, Augment, Diminish {}
    public record Ref(Token name) implements Material {}
    public record Answer(Token keyword, Material source) implements Material {}
    public record Transpose(Token keyword, Material source, int semitones) implements Material {}
    public record Invert(Token keyword, Material source) implements Material {}
    public record Retrograde(Token keyword, Material source) implements Material {}
    public record Augment(Token keyword, Material source) implements Material {}
    public record Diminish(Token keyword, Material source) implements Material {}

    public static String format(Fugue fugue) {
        StringBuilder out = new StringBuilder("Fugue \"" + fugue.title() + "\"\n");
        Header h = fugue.header();
        StringBuilder voices = new StringBuilder();
        for (Token voice : h.voices()) {
            if (voices.length() > 0) voices.append(", ");
            voices.append(voice.lexeme());
        }
        line(out, 1, "Header key=" + h.tonic().lexeme() + " " + h.mode().lexeme()
                + " time=" + h.beats().lexeme() + "/" + h.beatUnit().lexeme()
                + " tempo=" + h.tempo().lexeme() + " voices=" + voices);
        for (Definition definition : fugue.definitions()) {
            StringBuilder notes = new StringBuilder();
            for (Token note : definition.notes()) notes.append(' ').append(note.lexeme());
            line(out, 1, "Definition " + definition.name().lexeme() + ":" + notes);
        }
        line(out, 1, "Exposition");
        for (Entry entry : fugue.exposition()) {
            line(out, 2, "Entry " + entry.voice().lexeme());
            for (Material material : entry.materials()) formatMaterial(material, out, 3);
        }
        return out.toString();
    }

    private static void formatMaterial(Material material, StringBuilder out, int depth) {
        if (material instanceof Ref ref) {
            line(out, depth, "Ref " + ref.name().lexeme());
        } else if (material instanceof Answer answer) {
            line(out, depth, "Answer");
            formatMaterial(answer.source(), out, depth + 1);
        } else if (material instanceof Transpose transpose) {
            line(out, depth, "Transpose " + transpose.semitones());
            formatMaterial(transpose.source(), out, depth + 1);
        } else if (material instanceof Invert invert) {
            line(out, depth, "Invert");
            formatMaterial(invert.source(), out, depth + 1);
        } else if (material instanceof Retrograde retrograde) {
            line(out, depth, "Retrograde");
            formatMaterial(retrograde.source(), out, depth + 1);
        } else if (material instanceof Augment augment) {
            line(out, depth, "Augment");
            formatMaterial(augment.source(), out, depth + 1);
        } else if (material instanceof Diminish diminish) {
            line(out, depth, "Diminish");
            formatMaterial(diminish.source(), out, depth + 1);
        }
    }

    private static void line(StringBuilder out, int depth, String text) {
        out.append("  ".repeat(depth)).append(text).append('\n');
    }
}