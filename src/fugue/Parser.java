package fugue;

import java.util.ArrayList;
import java.util.List;

import static fugue.Token.Kind.*;

/** Recursive descent: every grammar rule has its own method. */
public final class Parser {
    private final List<Token> tokens;
    private int current;

    public Parser(List<Token> tokens) {
        if (tokens.isEmpty() || tokens.get(tokens.size() - 1).kind() != EOF) {
            throw new IllegalArgumentException("Parser expects a token list that ends with EOF");
        }
        this.tokens = tokens;
    }

    // program = "fugue" STRING "{" header { definition } exposition "}" EOF ;
    public Ast.Fugue parse() {
        consume(FUGUE, "expected 'fugue' at the start of the program");
        Token title = consume(STRING_LITERAL, "expected the fugue title in quotes");
        consume(LBRACE, "expected '{' after the title");
        Ast.Header header = header();
        List<Ast.Definition> definitions = new ArrayList<>();
        while (check(IDENT)) definitions.add(definition());
        List<Ast.Entry> exposition = exposition();
        consume(RBRACE, "expected '}' at the end of the fugue");
        consume(EOF, "expected end of file");
        String text = title.lexeme();
        return new Ast.Fugue(text.substring(1, text.length() - 1), header, definitions, exposition);
    }

    // header = keyHeader timeHeader tempoHeader voicesHeader ;
    private Ast.Header header() {
        // keyHeader = "key" PITCHCLASS ( "major" | "minor" ) ";" ;
        consume(KEY, "expected 'key' (e.g. key C major;)");
        Token tonic = consume(PITCHCLASS, "expected a pitch after 'key', e.g. C or F#");
        if (!match(MAJOR, MINOR)) throw error(peek(), "expected 'major' or 'minor'");
        Token mode = previous();
        consume(SEMICOLON, "expected ';' after the key");

        // timeHeader = "time" NUMBER "/" NUMBER ";" ;
        consume(TIME, "expected 'time' (e.g. time 4/4;)");
        Token beats = consume(NUMBER, "expected the number of beats");
        consume(SLASH, "expected '/' in the time signature");
        Token beatUnit = consume(NUMBER, "expected the beat unit");
        consume(SEMICOLON, "expected ';' after the time signature");

        // tempoHeader = "tempo" NUMBER ";" ;
        consume(TEMPO, "expected 'tempo' (e.g. tempo 90;)");
        Token tempo = consume(NUMBER, "expected the tempo as a number");
        consume(SEMICOLON, "expected ';' after the tempo");

        // voicesHeader = "voices" IDENT { "," IDENT } ";" ;
        consume(VOICES, "expected 'voices' (e.g. voices soprano, alto;)");
        List<Token> voices = new ArrayList<>();
        do { voices.add(consume(IDENT, "expected a voice name")); }
        while (match(COMMA));
        consume(SEMICOLON, "expected ';' after the voices");

        return new Ast.Header(tonic, mode, beats, beatUnit, tempo, voices);
    }

    // definition = IDENT "=" ( NOTE | REST ) { NOTE | REST } ";" ;
    private Ast.Definition definition() {
        Token name = consume(IDENT, "expected a name");
        consume(ASSIGN, "expected '=' after the name");
        List<Token> notes = new ArrayList<>();
        do {
            if (check(NOTE) || check(REST)) notes.add(tokens.get(current++));
            else throw error(peek(), "expected a note (e.g. C4/4) or a rest (e.g. R/4)");
        } while (check(NOTE) || check(REST));
        consume(SEMICOLON, "expected ';' after the notes");
        return new Ast.Definition(name, notes);
    }

    // exposition = "exposition" "{" entry { entry } "}" ;
    private List<Ast.Entry> exposition() {
        consume(EXPOSITION, "expected 'exposition'");
        consume(LBRACE, "expected '{' after 'exposition'");
        List<Ast.Entry> entries = new ArrayList<>();
        do { entries.add(entry()); }
        while (check(IDENT));
        consume(RBRACE, "expected '}' at the end of the exposition");
        return entries;
    }

    // entry = IDENT ":" material { "," material } ";" ;
    private Ast.Entry entry() {
        Token voice = consume(IDENT, "expected a voice name");
        consume(COLON, "expected ':' after the voice name");
        List<Ast.Material> materials = new ArrayList<>();
        do { materials.add(material()); }
        while (match(COMMA));
        consume(SEMICOLON, "expected ';' after the entry");
        return new Ast.Entry(voice, materials);
    }

    // material = IDENT
    //          | "answer" "(" material ")"
    //          | "transpose" "(" material "," signedNumber ")"
    //          | "invert" "(" material ")"
    //          | "retrograde" "(" material ")"
    //          | "augment" "(" material ")"
    //          | "diminish" "(" material ")" ;
    private Ast.Material material() {
        if (match(IDENT)) return new Ast.Ref(previous());

        if (match(ANSWER)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'answer'");
            Ast.Material source = material();
            consume(RPAREN, "expected ')' after the argument");
            return new Ast.Answer(keyword, source);
        }
        if (match(TRANSPOSE)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'transpose'");
            Ast.Material source = material();
            consume(COMMA, "expected ',' and the number of semitones");
            int semitones = signedNumber();
            consume(RPAREN, "expected ')' after the semitones");
            return new Ast.Transpose(keyword, source, semitones);
        }
        if (match(INVERT)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'invert'");
            Ast.Material source = material();
            consume(RPAREN, "expected ')' after the argument");
            return new Ast.Invert(keyword, source);
        }
        if (match(RETROGRADE)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'retrograde'");
            Ast.Material source = material();
            consume(RPAREN, "expected ')' after the argument");
            return new Ast.Retrograde(keyword, source);
        }
        if (match(AUGMENT)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'augment'");
            Ast.Material source = material();
            consume(RPAREN, "expected ')' after the argument");
            return new Ast.Augment(keyword, source);
        }
        if (match(DIMINISH)) {
            Token keyword = previous();
            consume(LPAREN, "expected '(' after 'diminish'");
            Ast.Material source = material();
            consume(RPAREN, "expected ')' after the argument");
            return new Ast.Diminish(keyword, source);
        }
        throw error(peek(), "expected a melody name or answer/transpose/invert/retrograde/augment/diminish");
    }

    // signedNumber = [ "-" ] NUMBER ;
    private int signedNumber() {
        boolean negative = match(MINUS);
        Token number = consume(NUMBER, "expected a number");
        int value = Integer.parseInt(number.lexeme());   // the lexer already checked the range
        return negative ? -value : value;
    }

    private boolean match(Token.Kind... kinds) {
        for (Token.Kind kind : kinds) {
            if (check(kind)) { current++; return true; }
        }
        return false;
    }

    private Token consume(Token.Kind kind, String message) {
        if (check(kind)) return tokens.get(current++);
        throw error(peek(), message);
    }

    private boolean check(Token.Kind kind) { return peek().kind() == kind; }
    private Token peek() { return tokens.get(current); }
    private Token previous() { return tokens.get(current - 1); }

    private IllegalArgumentException error(Token token, String message) {
        return new IllegalArgumentException("Syntax error " + token.line() + ":"
                + token.column() + " at '" + (token.kind() == EOF ? "EOF" : token.lexeme())
                + "': " + message);
    }
}