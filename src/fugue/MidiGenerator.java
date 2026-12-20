package fugue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;

/**
 * Code generation: turns the checked program into a MIDI sequence.
 *
 * Track 0 holds the song information (tempo, time signature, key).
 * Every voice gets its own track and its own channel.
 * The first voice of the exposition enters at the start, and every next voice enters
 * one subject length later. A voice plays its materials one after another.
 */
public final class MidiGenerator {
    private static final int TICKS_PER_QUARTER = 480;
    private static final int TICKS_PER_SIXTEENTH = TICKS_PER_QUARTER / 4;
    private static final int VELOCITY = 80;
    private static final int INSTRUMENT = 19;      // General MIDI: church organ

    private MidiGenerator() {}

    /** Builds the MIDI sequence. The program must already have passed the semantic analysis. */
    public static Sequence generate(Ast.Fugue fugue, Map<String, Melody> melodies)
            throws InvalidMidiDataException {
        Sequence sequence = new Sequence(Sequence.PPQ, TICKS_PER_QUARTER);
        addInfoTrack(sequence.createTrack(), fugue.header());

        List<Ast.Entry> entries = fugue.exposition();
        List<Token> voices = fugue.header().voices();
        Ast.Material subject = entries.get(0).materials().get(0);
        int subjectLength = SemanticAnalyzer.evaluate(subject, melodies).duration();   // in sixteenths

        for (int i = 0; i < entries.size(); i++) {
            Ast.Entry entry = entries.get(i);
            int channel = indexOf(voices, entry.voice().lexeme());
            addVoiceTrack(sequence.createTrack(), entry, channel, i * subjectLength, melodies);
        }
        return sequence;
    }

    /** Builds the sequence and writes it to a standard MIDI file. */
    public static void write(Ast.Fugue fugue, Map<String, Melody> melodies, File file)
            throws InvalidMidiDataException, IOException {
        MidiSystem.write(generate(fugue, melodies), 1, file);
    }

    private static void addInfoTrack(Track track, Ast.Header header) throws InvalidMidiDataException {
        int tempo = Integer.parseInt(header.tempo().lexeme());
        int microsecondsPerQuarter = 60_000_000 / tempo;
        track.add(meta(0x51, new byte[] {
                (byte) (microsecondsPerQuarter >> 16),
                (byte) (microsecondsPerQuarter >> 8),
                (byte) microsecondsPerQuarter}, 0));

        int beats = Integer.parseInt(header.beats().lexeme());
        int beatUnit = Integer.parseInt(header.beatUnit().lexeme());
        int beatUnitPower = Integer.numberOfTrailingZeros(beatUnit);   // 4 -> 2, 8 -> 3
        track.add(meta(0x58, new byte[] {(byte) beats, (byte) beatUnitPower, 24, 8}, 0));

        boolean major = header.mode().kind() == Token.Kind.MAJOR;
        int sharps = sharpsInKey(pitchClass(header.tonic().lexeme()), major);
        track.add(meta(0x59, new byte[] {(byte) sharps, (byte) (major ? 0 : 1)}, 0));
    }

    private static void addVoiceTrack(Track track, Ast.Entry entry, int channel, int startSixteenths,
                                      Map<String, Melody> melodies) throws InvalidMidiDataException {
        track.add(meta(0x03, entry.voice().lexeme().getBytes(StandardCharsets.UTF_8), 0));
        track.add(new MidiEvent(new ShortMessage(ShortMessage.PROGRAM_CHANGE, channel, INSTRUMENT, 0), 0));

        long tick = (long) startSixteenths * TICKS_PER_SIXTEENTH;
        for (Ast.Material material : entry.materials()) {
            Melody melody = SemanticAnalyzer.evaluate(material, melodies);
            for (Melody.Note note : melody.notes()) {
                long end = tick + (long) note.duration() * TICKS_PER_SIXTEENTH;
                if (note.isRest()) {                       // a rest only moves time forward
                    tick = end;
                    continue;
                }
                track.add(new MidiEvent(
                        new ShortMessage(ShortMessage.NOTE_ON, channel, note.pitch(), VELOCITY), tick));
                track.add(new MidiEvent(
                        new ShortMessage(ShortMessage.NOTE_OFF, channel, note.pitch(), 0), end));
                tick = end;
            }
        }
    }

    private static MidiEvent meta(int type, byte[] data, long tick) throws InvalidMidiDataException {
        return new MidiEvent(new MetaMessage(type, data, data.length), tick);
    }

    private static int indexOf(List<Token> voices, String name) {
        for (int i = 0; i < voices.size(); i++) {
            if (voices.get(i).lexeme().equals(name)) return i;
        }
        throw new IllegalStateException("Unknown voice: " + name);
    }

    /** C = 0, C# = 1, ... B = 11. The lexer guarantees the spelling (A-G, optional # or b). */
    private static int pitchClass(String text) {
        int base = switch (text.charAt(0)) {
            case 'C' -> 0;
            case 'D' -> 2;
            case 'E' -> 4;
            case 'F' -> 5;
            case 'G' -> 7;
            case 'A' -> 9;
            default -> 11;
        };
        if (text.length() > 1) base += text.charAt(1) == '#' ? 1 : -1;
        return Math.floorMod(base, 12);
    }

    /** Number of sharps (positive) or flats (negative) in the key signature. */
    private static int sharpsInKey(int tonic, boolean major) {
        int[] majorKeys = {0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5};
        int[] minorKeys = {-3, 4, -1, -6, 1, -4, 3, -2, 5, 0, -5, 2};
        return major ? majorKeys[tonic] : minorKeys[tonic];
    }
}