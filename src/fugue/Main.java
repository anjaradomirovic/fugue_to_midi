package fugue;

import java.io.File;
import java.util.List;
import java.util.Map;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.Sequencer;

/** Compiles a sample program to a MIDI file and plays it. */
public final class Main {
    private static final boolean PLAY = true;      // set to false to only write the file

    public static void main(String[] args) throws Exception {
        String source = """
                fugue "Little Fugue" {
                    key C major;
                    time 4/4;
                    tempo 90;
                    voices soprano, alto, bass;

                    subject        = C4/4 D4/4 E4/4 C4/4 G4/2 E4/2 ;
                    countersubject = E4/4 F4/4 G4/4 E4/4 D4/2 C4/2 ;

                    exposition {
                        alto    : subject, countersubject;
                        soprano : answer(subject), countersubject;
                        bass    : transpose(invert(subject), -12);
                    }
                }
                """;

        try {
            List<Token> tokens = Lexer.tokenize(source);                      // 1. lexical analysis
            Ast.Fugue fugue = new Parser(tokens).parse();                     // 2. syntax analysis
            System.out.print(Ast.format(fugue));
            Map<String, Melody> melodies = SemanticAnalyzer.analyze(fugue);   // 3. semantic analysis

            File file = new File("little_fugue.mid");
            MidiGenerator.write(fugue, melodies, file);                       // 4. code generation
            System.out.println("\nWritten: " + file.getAbsolutePath());

            if (PLAY) play(MidiGenerator.generate(fugue, melodies));
        } catch (IllegalArgumentException ex) {
            System.err.println(ex.getMessage());
        }
    }

    private static void play(Sequence sequence) throws Exception {
        Sequencer sequencer = MidiSystem.getSequencer();
        sequencer.open();
        sequencer.setSequence(sequence);
        sequencer.start();
        while (sequencer.isRunning()) Thread.sleep(200);
        Thread.sleep(500);                         // let the last note fade
        sequencer.close();
    }
}