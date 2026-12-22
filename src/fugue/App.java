package fugue;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.Sequencer;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.KeyStroke;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.JOptionPane;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.BadLocationException;

/**
 * Window for the fugue compiler: the program text and a Run button on top,
 * a piano-roll view of the fugue below, with a line that moves while it plays.
 * Run this class (not Main) to start the window.
 */
public final class App {
    private static final String SAMPLE = """
            // Fugue in A minor - original piece in the style of J. S. Bach
             fugue "Fugue in A minor" {
                 key A minor; time 4/4; tempo 84; voices soprano, alto, bass;
            
                 subject = E5/8 A4/8 A4/16 G#4/16 A4/16 B4/16 C5/8 A4/8
                           D5/16 C5/16 B4/16 C5/16 B4/8 E5/8
                           D5/16 C5/16 B4/16 A4/16 G#4/8 B4/8 A4/4 ;
            
                 countersubject = G#4/4 C5/8 A4/8 C5/4 A4/8 G4/8
                                  B4/4 A4/8 G4/8 B4/4 C5/8 A4/8 ;
            
                 free = E4/8 F4/8 E4/8 F4/8 E4/8 C4/8 A3/8 G3/8
                        G#3/8 G3/8 A3/8 G3/8 G#3/8 G3/8 A3/8 F3/8 ;
            
                 codaSoprano = F5/4 E5/4 B4/4 G#4/4 A4/1 ;
                 codaAlto    = D4/4 C4/4 B3/4 E4/4 C4/1 ;
                 codaBass    = D3/2 E3/2 A2/1 ;
            
                 exposition {
                     alto    : subject, countersubject, free, codaAlto;
                     soprano : answer(subject), countersubject, codaSoprano;
                     bass    : transpose(subject, -24), codaBass;
                 }
             }
            """;

    private final JTextArea editor = new JTextArea(SAMPLE, 15, 70);
    private final JLabel status = new JLabel(" ");
    private final PianoRoll roll = new PianoRoll();
    private final Timer timer = new Timer(30, e -> updatePlayhead());
    private Sequencer sequencer;
    private Synthesizer synthesizer;
    private JFrame frame;
    private File currentFile;                          // the program file that is open, or null

    /**
     * The sequencer reports the moment it SENDS a note, and the sound card plays it later,
     * so the red line is drawn this many milliseconds behind the sequencer.
     * If the line runs ahead of the sound, make it bigger; if it lags behind, make it smaller.
     */
    private static final long PLAYHEAD_DELAY_MICROS = 250_000;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new App().show());
    }

    private void show() {
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        editor.setTabSize(4);

        JButton run = new JButton("Run");
        JButton stop = new JButton("Stop");
        JButton open = new JButton("Open");
        JButton save = new JButton("Save");
        JButton export = new JButton("Export MIDI");
        run.addActionListener(e -> run());
        stop.addActionListener(e -> stop());
        open.addActionListener(e -> openFile());
        save.addActionListener(e -> saveFile());
        export.addActionListener(e -> exportMidi());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        buttons.add(run);
        buttons.add(stop);
        buttons.add(open);
        buttons.add(save);
        buttons.add(export);
        buttons.add(status);

        JScrollPane editorScroll = new JScrollPane(editor);
        editorScroll.setRowHeaderView(new LineNumbers(editor));
        editor.setRows(12);

        JPanel top = new JPanel(new BorderLayout());
        top.add(editorScroll, BorderLayout.CENTER);
        top.add(buttons, BorderLayout.SOUTH);

        roll.setOnSeek(tick -> {                       // clicking the view jumps to that moment
            if (sequencer != null && sequencer.isOpen() && sequencer.getSequence() != null) {
                sequencer.setTickPosition(tick);
                roll.setPosition(tick);
            }
        });

        frame = new JFrame("Fugue compiler");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (sequencer != null) sequencer.close();
                if (synthesizer != null) synthesizer.close();
            }
        });
        // the divider between the editor and the piano roll can be dragged up and down
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, roll);
        split.setContinuousLayout(true);
        split.setOneTouchExpandable(true);
        split.setResizeWeight(0.4);
        roll.setMinimumSize(new Dimension(100, 150));
        frame.add(split, BorderLayout.CENTER);
        shortcut(frame, KeyEvent.VK_ENTER, "run", this::run);       // Ctrl+Enter
        shortcut(frame, KeyEvent.VK_S, "save", this::saveFile);     // Ctrl+S
        shortcut(frame, KeyEvent.VK_O, "open", this::openFile);     // Ctrl+O
        frame.setSize(1000, 760);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    /** Compiles the program in the editor and plays the result. */
    private void run() {
        stop();
        try {
            List<Token> tokens = Lexer.tokenize(editor.getText());              // 1. lexical analysis
            Ast.Fugue fugue = new Parser(tokens).parse();                       // 2. syntax analysis
            Map<String, Melody> melodies = SemanticAnalyzer.analyze(fugue);     // 3. semantic analysis
            Sequence sequence = MidiGenerator.generate(fugue, melodies);        // 4. code generation

            roll.setSequence(sequence);
            showMessage("Compiled \"" + fugue.title() + "\"", false);

            if (sequencer == null) {
                // our own synthesizer, so that we know its latency (see EXTRA_DELAY_MICROS)
                sequencer = MidiSystem.getSequencer(false);
                synthesizer = MidiSystem.getSynthesizer();
                synthesizer.open();
                sequencer.open();
                sequencer.getTransmitter().setReceiver(synthesizer.getReceiver());
            }
            sequencer.setSequence(sequence);
            sequencer.setTickPosition(0);
            sequencer.start();
            timer.start();
        } catch (IllegalArgumentException ex) {
            showMessage(ex.getMessage(), true);
            moveCaretToError(ex.getMessage());
        } catch (Exception ex) {
            showMessage("MIDI error: " + ex.getMessage(), true);
        }
    }

    private void stop() {
        timer.stop();
        if (sequencer != null && sequencer.isOpen()) sequencer.stop();
    }

    private void updatePlayhead() {
        if (sequencer == null) return;
        if (sequencer.isRunning()) {
            roll.setPosition(audibleTick());
        } else {                                       // the fugue has finished
            timer.stop();
            roll.setPosition(0);
        }
    }

    /** The tick that is being heard right now: the sequencer position minus the playback delay. */
    private long audibleTick() {
        long delayMicros = PLAYHEAD_DELAY_MICROS;
        double microsPerTick = sequencer.getTempoInMPQ() / sequencer.getSequence().getResolution();
        long delayTicks = (long) (delayMicros / microsPerTick);
        return Math.max(0, sequencer.getTickPosition() - delayTicks);
    }

    private static void shortcut(JFrame frame, int key, String name, Runnable action) {
        frame.getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK), name);
        frame.getRootPane().getActionMap().put(name, new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { action.run(); }
        });
    }

    /** Loads a program from a text file into the editor. */
    private void openFile() {
        JFileChooser chooser = chooser("Open program", currentFile);
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        try {
            editor.setText(Files.readString(file.toPath(), StandardCharsets.UTF_8));
            editor.setCaretPosition(0);
            currentFile = file;
            frame.setTitle("Fugue compiler - " + file.getName());
            showMessage("Opened " + file.getName(), false);
        } catch (IOException ex) {
            showMessage("Cannot open the file: " + ex.getMessage(), true);
        }
    }

    /** Saves the program text to a text file (.fuga). */
    private void saveFile() {
        JFileChooser chooser = chooser("Save program", currentFile);
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File file = withExtension(chooser.getSelectedFile(), ".fuga");
        if (!confirmOverwrite(file)) return;
        try {
            Files.writeString(file.toPath(), editor.getText(), StandardCharsets.UTF_8);
            currentFile = file;
            frame.setTitle("Fugue compiler - " + file.getName());
            showMessage("Saved " + file.getName(), false);
        } catch (IOException ex) {
            showMessage("Cannot save the file: " + ex.getMessage(), true);
        }
    }

    /** Compiles the program in the editor and writes the result to a .mid file. */
    private void exportMidi() {
        try {
            Ast.Fugue fugue = new Parser(Lexer.tokenize(editor.getText())).parse();
            Map<String, Melody> melodies = SemanticAnalyzer.analyze(fugue);

            File suggested = currentFile == null ? null
                    : new File(currentFile.getParentFile(), baseName(currentFile) + ".mid");
            JFileChooser chooser = chooser("Export MIDI", suggested);
            chooser.setFileFilter(new FileNameExtensionFilter("MIDI files (*.mid)", "mid"));
            if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
            File file = withExtension(chooser.getSelectedFile(), ".mid");
            if (!confirmOverwrite(file)) return;

            MidiGenerator.write(fugue, melodies, file);
            showMessage("Exported " + file.getName(), false);
        } catch (IllegalArgumentException ex) {
            showMessage(ex.getMessage(), true);
            moveCaretToError(ex.getMessage());
        } catch (Exception ex) {
            showMessage("Cannot export: " + ex.getMessage(), true);
        }
    }

    private static JFileChooser chooser(String title, File start) {
        JFileChooser chooser = new JFileChooser(start != null ? start.getParentFile() : new File("."));
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("Fugue programs (*.fuga, *.txt)", "fuga", "txt"));
        if (start != null) chooser.setSelectedFile(start);
        return chooser;
    }

    private static File withExtension(File file, String extension) {
        return file.getName().contains(".") ? file : new File(file.getPath() + extension);
    }

    private static String baseName(File file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private boolean confirmOverwrite(File file) {
        return !file.exists() || JOptionPane.showConfirmDialog(frame,
                file.getName() + " already exists. Overwrite it?", "Confirm",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    private void showMessage(String text, boolean error) {
        status.setForeground(error ? new Color(0xB00020) : new Color(0x1B7F3B));
        status.setText(text);
    }

    /** Error messages contain "line:column"; put the cursor there. */
    private void moveCaretToError(String message) {
        Matcher matcher = Pattern.compile("(\\d+):(\\d+)").matcher(message);
        if (!matcher.find()) return;
        try {
            int line = Integer.parseInt(matcher.group(1)) - 1;
            int column = Integer.parseInt(matcher.group(2)) - 1;
            editor.requestFocusInWindow();
            editor.setCaretPosition(editor.getLineStartOffset(line) + column);
        } catch (BadLocationException | NumberFormatException ex) {
            // the message had no usable position, leave the cursor alone
        }
    }

    /** Line numbers next to the editor. */
    static final class LineNumbers extends JPanel {
        private final JTextArea area;

        LineNumbers(JTextArea area) {
            this.area = area;
            setBackground(new Color(0xF3F3F3));
            area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { resize(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { resize(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { resize(); }
            });
            resize();
        }

        private void resize() {
            FontMetrics fm = getFontMetrics(area.getFont());
            int digits = String.valueOf(Math.max(1, area.getLineCount())).length();
            setPreferredSize(new Dimension(fm.charWidth('0') * (digits + 1) + 10, 1));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setFont(area.getFont());
            g.setColor(Color.GRAY);
            FontMetrics fm = g.getFontMetrics();
            java.awt.Rectangle clip = g.getClipBounds();
            try {
                int line = area.getLineOfOffset(area.viewToModel2D(new java.awt.Point(0, clip.y)));
                for (; line < area.getLineCount(); line++) {
                    java.awt.Rectangle r = area.modelToView2D(area.getLineStartOffset(line)).getBounds();
                    if (r.y > clip.y + clip.height) break;
                    String text = String.valueOf(line + 1);
                    g.drawString(text, getWidth() - fm.stringWidth(text) - 6, r.y + r.height - fm.getDescent());
                }
            } catch (BadLocationException ex) {
                // the text changed while painting, the next repaint will be correct
            }
        }
    }

    /** Piano-roll view: time goes left to right, pitch goes bottom to top, one color per voice. */
    static final class PianoRoll extends JPanel {
        private record NoteBox(int voice, long start, long end, int pitch) {}

        private static final Color[] COLORS = {
                new Color(0x2E86DE), new Color(0xEE5253), new Color(0x10AC84), new Color(0xFF9F43),
                new Color(0x5F27CD), new Color(0x01A3A4), new Color(0xC4568A), new Color(0x8395A7)};
        private static final int LEFT = 44, RIGHT = 16, TOP = 34, BOTTOM = 26;

        private final List<NoteBox> notes = new ArrayList<>();
        private final List<String> voiceNames = new ArrayList<>();
        private long totalTicks;
        private long ticksPerBar = 1920;
        private int minPitch;
        private int maxPitch;
        private long position;
        private LongConsumer onSeek = tick -> {};

        PianoRoll() {
            setBackground(Color.WHITE);
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { seek(e.getX()); }
                @Override public void mouseDragged(MouseEvent e) { seek(e.getX()); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        void setOnSeek(LongConsumer onSeek) { this.onSeek = onSeek; }

        void setPosition(long tick) {
            position = tick;
            repaint();
        }

        /** Reads the notes back from the generated MIDI sequence. */
        void setSequence(Sequence sequence) {
            notes.clear();
            voiceNames.clear();
            position = 0;
            totalTicks = sequence.getTickLength();
            minPitch = 127;
            maxPitch = 0;

            Track[] tracks = sequence.getTracks();
            for (MidiEvent event : eventsOf(tracks[0])) {              // track 0: time signature
                if (event.getMessage() instanceof MetaMessage meta && meta.getType() == 0x58) {
                    byte[] data = meta.getData();
                    ticksPerBar = (long) data[0] * sequence.getResolution() * 4 / (1 << data[1]);
                }
            }
            for (int t = 1; t < tracks.length; t++) {                  // one track per voice
                String name = "voice " + t;
                Map<Integer, Long> started = new HashMap<>();
                for (MidiEvent event : eventsOf(tracks[t])) {
                    MidiMessage message = event.getMessage();
                    if (message instanceof MetaMessage meta && meta.getType() == 0x03) {
                        name = new String(meta.getData());
                    } else if (message instanceof ShortMessage sm) {
                        boolean on = sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() > 0;
                        boolean off = sm.getCommand() == ShortMessage.NOTE_OFF
                                || (sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() == 0);
                        if (on) {
                            started.put(sm.getData1(), event.getTick());
                        } else if (off && started.containsKey(sm.getData1())) {
                            long start = started.remove(sm.getData1());
                            notes.add(new NoteBox(t - 1, start, event.getTick(), sm.getData1()));
                            minPitch = Math.min(minPitch, sm.getData1());
                            maxPitch = Math.max(maxPitch, sm.getData1());
                        }
                    }
                }
                voiceNames.add(name);
            }
            repaint();
        }

        private static List<MidiEvent> eventsOf(Track track) {
            List<MidiEvent> events = new ArrayList<>();
            for (int i = 0; i < track.size(); i++) events.add(track.get(i));
            return events;
        }

        private int plotWidth() { return Math.max(1, getWidth() - LEFT - RIGHT); }
        private int plotHeight() { return Math.max(1, getHeight() - TOP - BOTTOM); }
        private double x(long tick) { return LEFT + (double) tick * plotWidth() / totalTicks; }

        private void seek(int mouseX) {
            if (totalTicks == 0) return;
            long tick = (long) ((mouseX - LEFT) * (double) totalTicks / plotWidth());
            onSeek.accept(Math.max(0, Math.min(totalTicks, tick)));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));

            if (notes.isEmpty()) {
                g2.setColor(Color.GRAY);
                g2.drawString("Press Run to compile the program and play the fugue.", LEFT, TOP + 20);
                return;
            }

            int rows = maxPitch - minPitch + 3;                        // one empty row above and below
            double rowHeight = (double) plotHeight() / rows;
            int plotBottom = TOP + plotHeight();

            // horizontal lines at every C
            g2.setColor(new Color(0xE3E3E3));
            for (int pitch = minPitch - 1; pitch <= maxPitch + 1; pitch++) {
                if (pitch % 12 != 0) continue;
                int y = (int) (TOP + (maxPitch + 1 - pitch) * rowHeight + rowHeight / 2);
                g2.drawLine(LEFT, y, LEFT + plotWidth(), y);
                g2.setColor(Color.GRAY);
                g2.drawString("C" + (pitch / 12 - 1), 8, y + 4);
                g2.setColor(new Color(0xE3E3E3));
            }

            // vertical lines at every bar, with the bar number below
            for (long tick = 0; tick < totalTicks; tick += ticksPerBar) {
                int x = (int) x(tick);
                g2.setColor(new Color(0xD0D0D0));
                g2.drawLine(x, TOP, x, plotBottom);
                g2.setColor(Color.GRAY);
                g2.drawString(String.valueOf(tick / ticksPerBar + 1), x + 3, plotBottom + 16);
            }
            g2.setColor(new Color(0xD0D0D0));
            g2.drawRect(LEFT, TOP, plotWidth(), plotHeight());

            // notes
            for (NoteBox note : notes) {
                int x1 = (int) x(note.start());
                int x2 = (int) x(note.end());
                int y = (int) (TOP + (maxPitch + 1 - note.pitch()) * rowHeight);
                int height = Math.max(4, (int) rowHeight - 2);
                Color color = COLORS[note.voice() % COLORS.length];
                g2.setColor(color);
                g2.fillRoundRect(x1, y + 1, Math.max(2, x2 - x1 - 1), height, 5, 5);
                g2.setColor(color.darker());
                g2.drawRoundRect(x1, y + 1, Math.max(2, x2 - x1 - 1), height, 5, 5);
            }

            // legend
            int legendX = LEFT;
            for (int i = 0; i < voiceNames.size(); i++) {
                g2.setColor(COLORS[i % COLORS.length]);
                g2.fillRoundRect(legendX, 12, 12, 12, 4, 4);
                g2.setColor(Color.DARK_GRAY);
                g2.drawString(voiceNames.get(i), legendX + 18, 23);
                legendX += 40 + g2.getFontMetrics().stringWidth(voiceNames.get(i));
            }

            // playhead
            int playX = (int) x(Math.min(position, totalTicks));
            g2.setColor(new Color(0xD81B60));
            g2.setStroke(new BasicStroke(2f));
            g2.drawLine(playX, TOP - 6, playX, plotBottom);
        }
    }
}