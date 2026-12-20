package fugue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static fugue.Token.Kind.*;

/**
 * Hand-written lexer for the fugue language.
 *
 * Reads the source one character at a time and builds a list of tokens.
 * Whitespace and comments (// until end of line) are skipped.
 * The list always ends with an EOF token.
 */
public final class Lexer {
    /** Allowed durations: 1 is a whole note, 4 is a quarter note, and so on. */
    private static final Set<String> DURATIONS = Set.of("1", "2", "4", "8", "16");

    private final String source;
    private final List<Token> tokens = new ArrayList<>();
    private int current;
    private int line = 1;
    private int column = 1;

    private Lexer(String source) {
        // the same line breaks on every operating system
        this.source = source.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** Turns source text into a list of tokens. Throws IllegalArgumentException on the first error. */
    public static List<Token> tokenize(String source) {
        return new Lexer(source).scan();
    }

    private List<Token> scan() {
        while (!atEnd()) {
            scanOne();
        }
        tokens.add(new Token(EOF, "", line, column));
        return List.copyOf(tokens);
    }

    /** Recognizes one token (or skips whitespace or a comment). */
    private void scanOne() {
        int start = current;
        int startLine = line;
        int startColumn = column;
        char c = consume();

        if (c == ' ' || c == '\t' || c == '\n') return;

        if (c == '/' && match('/')) {              // comment until end of line
            while (!atEnd() && peek() != '\n') consume();
            return;
        }

        if (isDigit(c)) {                          // integer
            while (isDigit(peek())) consume();
            String text = source.substring(start, current);
            checkNumber(text, startLine, startColumn);
            add(NUMBER, text, startLine, startColumn);
            return;
        }

        if (isLower(c) || c == '_') {              // keyword or identifier
            while (isIdentPart(peek())) consume();
            String text = source.substring(start, current);
            add(keywordOrIdent(text), text, startLine, startColumn);
            return;
        }

        if (c == 'R') {                            // rest: R/4
            rest(start, startLine, startColumn);
            return;
        }

        if (isPitchLetter(c)) {                    // note (C4/4) or pitch class (C)
            noteOrPitchClass(start, startLine, startColumn);
            return;
        }

        if (c == '"') {                            // string on a single line
            while (!atEnd() && peek() != '"' && peek() != '\n') consume();
            if (atEnd() || peek() != '"') {
                throw error(startLine, startColumn, "unterminated string literal");
            }
            consume();                             // closing quote
            add(STRING_LITERAL, source.substring(start, current), startLine, startColumn);
            return;
        }

        Token.Kind kind = switch (c) {
            case '{' -> LBRACE;
            case '}' -> RBRACE;
            case '(' -> LPAREN;
            case ')' -> RPAREN;
            case ';' -> SEMICOLON;
            case ':' -> COLON;
            case ',' -> COMMA;
            case '=' -> ASSIGN;
            case '/' -> SLASH;
            case '-' -> MINUS;
            default -> throw error(startLine, startColumn, "unexpected character '" + c + "'");
        };
        add(kind, String.valueOf(c), startLine, startColumn);
    }

    /**
     * The first letter (A-G) has already been read. The spelling is:
     *   NOTE:       letter [# or b] octave(0-9) '/' duration   e.g. C4/4, F#3/8
     *   PITCHCLASS: letter [# or b]                            e.g. C, F#
     */
    private void noteOrPitchClass(int start, int startLine, int startColumn) {
        if (peek() == '#' || peek() == 'b') consume();   // accidental

        if (!isDigit(peek())) {                          // pitch without octave
            if (isIdentPart(peek())) {
                throw error(startLine, startColumn, "invalid pitch or note spelling");
            }
            add(PITCHCLASS, source.substring(start, current), startLine, startColumn);
            return;
        }

        consume();                                       // octave, a single digit
        if (isDigit(peek())) {
            throw error(startLine, startColumn, "octave must be a single digit from 0 to 9");
        }
        if (!match('/')) {
            throw error(startLine, startColumn, "note must have a duration, e.g. C4/4");
        }

        readDuration(startLine, startColumn);
        add(NOTE, source.substring(start, current), startLine, startColumn);
    }

    /** The letter R has already been read. The spelling is: REST: 'R' '/' duration, e.g. R/4. */
    private void rest(int start, int startLine, int startColumn) {
        if (!match('/')) {
            throw error(startLine, startColumn, "rest must have a duration, e.g. R/4");
        }
        readDuration(startLine, startColumn);
        add(REST, source.substring(start, current), startLine, startColumn);
    }

    /** Reads the digits after the '/' and checks that they are an allowed duration. */
    private void readDuration(int startLine, int startColumn) {
        int durationStart = current;
        while (isDigit(peek())) consume();
        String duration = source.substring(durationStart, current);
        if (!DURATIONS.contains(duration)) {
            throw error(startLine, startColumn,
                    "invalid duration '/" + duration + "' (allowed: 1, 2, 4, 8, 16)");
        }
        if (isIdentPart(peek())) {
            throw error(startLine, startColumn, "invalid spelling");
        }
    }

    private static Token.Kind keywordOrIdent(String text) {
        return switch (text) {
            case "fugue" -> FUGUE;
            case "key" -> KEY;
            case "time" -> TIME;
            case "tempo" -> TEMPO;
            case "voices" -> VOICES;
            case "exposition" -> EXPOSITION;
            case "major" -> MAJOR;
            case "minor" -> MINOR;
            case "answer" -> ANSWER;
            case "transpose" -> TRANSPOSE;
            case "invert" -> INVERT;
            case "retrograde" -> RETROGRADE;
            case "augment" -> AUGMENT;
            case "diminish" -> DIMINISH;
            default -> IDENT;
        };
    }

    private void checkNumber(String text, int startLine, int startColumn) {
        try {
            Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            throw error(startLine, startColumn, "integer is out of int range: " + text);
        }
    }

    private IllegalArgumentException error(int errorLine, int errorColumn, String message) {
        return new IllegalArgumentException("Lexical error " + errorLine + ":" + errorColumn + ": " + message);
    }

    private void add(Token.Kind kind, String text, int startLine, int startColumn) {
        tokens.add(new Token(kind, text, startLine, startColumn));
    }

    private boolean atEnd() { return current >= source.length(); }

    private char peek() { return atEnd() ? '\0' : source.charAt(current); }

    /** Returns the current character and moves on, keeping track of line and column. */
    private char consume() {
        char c = source.charAt(current++);
        if (c == '\n') { line++; column = 1; }
        else column++;
        return c;
    }

    /** If the next character is the expected one, reads it and returns true. */
    private boolean match(char expected) {
        if (atEnd() || source.charAt(current) != expected) return false;
        consume();
        return true;
    }

    private static boolean isDigit(char c) { return c >= '0' && c <= '9'; }
    private static boolean isLower(char c) { return c >= 'a' && c <= 'z'; }
    private static boolean isPitchLetter(char c) { return c >= 'A' && c <= 'G'; }
    private static boolean isIdentPart(char c) {
        return isLower(c) || (c >= 'A' && c <= 'Z') || c == '_' || isDigit(c);
    }
}