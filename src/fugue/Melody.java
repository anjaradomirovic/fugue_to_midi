package fugue;

import java.util.ArrayList;
import java.util.List;

/**
 * A melody: a list of notes.
 * Pitches are MIDI numbers (C4 = 60). Durations are counted in sixteenth notes
 * (a whole note is 16, a quarter note is 4, an eighth note is 2).
 */
public record Melody(List<Note> notes) {
    public static final int MIN_PITCH = 0;
    public static final int MAX_PITCH = 127;

    /** Pitch of a rest (a silence). Rests have a duration but no sound. */
    public static final int REST_PITCH = -1;

    public record Note(int pitch, int duration) {
        public boolean isRest() { return pitch == REST_PITCH; }
    }

    public Melody { notes = List.copyOf(notes); }

    /** Decodes a NOTE token such as C4/4 or F#3/8, or a REST token such as R/4. */
    public static Note decode(Token token) {
        String text = token.lexeme();
        if (token.kind() == Token.Kind.REST) {
            return new Note(REST_PITCH, 16 / Integer.parseInt(text.substring(2)));
        }
        int i = 0;
        int base = switch (text.charAt(i++)) {
            case 'C' -> 0;
            case 'D' -> 2;
            case 'E' -> 4;
            case 'F' -> 5;
            case 'G' -> 7;
            case 'A' -> 9;
            case 'B' -> 11;
            default -> throw new IllegalArgumentException("Not a note: " + text);
        };
        int accidental = 0;
        if (text.charAt(i) == '#') { accidental = 1; i++; }
        else if (text.charAt(i) == 'b') { accidental = -1; i++; }
        int octave = text.charAt(i++) - '0';
        i++;                                              // the '/'
        int denominator = Integer.parseInt(text.substring(i));
        return new Note(12 * (octave + 1) + base + accidental, 16 / denominator);
    }

    public static boolean inMidiRange(int pitch) {
        return pitch >= MIN_PITCH && pitch <= MAX_PITCH;
    }

    /** Total length in sixteenth notes. */
    public int duration() {
        int sum = 0;
        for (Note note : notes) sum += note.duration();
        return sum;
    }

    public boolean fitsMidiRange() {
        for (Note note : notes) {
            if (!note.isRest() && !inMidiRange(note.pitch())) return false;
        }
        return true;
    }

    /** Every pitch moved by the given number of semitones. */
    public Melody transposed(int semitones) {
        List<Note> result = new ArrayList<>();
        for (Note note : notes) {
            result.add(note.isRest() ? note : new Note(note.pitch() + semitones, note.duration()));
        }
        return new Melody(result);
    }

    /** Intervals turned upside down around the first note. */
    public Melody inverted() {
        int axis = -1;
        for (Note note : notes) {                         // the first real note, rests are skipped
            if (!note.isRest()) { axis = note.pitch(); break; }
        }
        if (axis < 0) return this;                        // only rests
        List<Note> result = new ArrayList<>();
        for (Note note : notes) {
            result.add(note.isRest() ? note : new Note(2 * axis - note.pitch(), note.duration()));
        }
        return new Melody(result);
    }

    /** Every duration twice as long (augmentation). */
    public Melody augmented() {
        List<Note> result = new ArrayList<>();
        for (Note note : notes) result.add(new Note(note.pitch(), note.duration() * 2));
        return new Melody(result);
    }

    /** True if every duration can be halved (diminution needs even durations). */
    public boolean canBeDiminished() {
        for (Note note : notes) {
            if (note.duration() % 2 != 0) return false;
        }
        return true;
    }

    /** Every duration half as long (diminution). Call canBeDiminished() first. */
    public Melody diminished() {
        List<Note> result = new ArrayList<>();
        for (Note note : notes) result.add(new Note(note.pitch(), note.duration() / 2));
        return new Melody(result);
    }

    /** The notes in reverse order (each note keeps its own duration). */
    public Melody reversed() {
        List<Note> result = new ArrayList<>(notes);
        java.util.Collections.reverse(result);
        return new Melody(result);
    }
}