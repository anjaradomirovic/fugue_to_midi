package fugue;

/** A token: its kind, the matched text, and its line and column (both start at 1). */
public record Token(Kind kind, String lexeme, int line, int column) {
    public enum Kind {
        // keywords
        FUGUE, KEY, TIME, TEMPO, VOICES, EXPOSITION,
        MAJOR, MINOR,
        ANSWER, TRANSPOSE, INVERT, RETROGRADE, AUGMENT, DIMINISH,

        // tokens with variable text
        IDENT,          // subject, alto, soprano
        NUMBER,         // 90, 4
        STRING_LITERAL, // "Little Fugue" (lexeme includes the quotes)
        NOTE,           // C4/4, F#3/8, Bb2/16
        REST,           // R/4 (a silence of a quarter note)
        PITCHCLASS,     // C, F#, Bb (a pitch without octave, used only in the key header)

        // symbols
        LBRACE, RBRACE, LPAREN, RPAREN,
        SEMICOLON, COLON, COMMA,
        ASSIGN, SLASH, MINUS,

        EOF
    }

    @Override
    public String toString() {
        return kind + (lexeme.isEmpty() ? "" : " '" + lexeme + "'") + " @" + line + ":" + column;
    }
}