import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ListSelectionEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.*;
import java.util.List;

/**
 * 4x4 Three in a Row.
 *
 * Three screens share one solved table of all 900,900 positions (Boards):
 *  - Play:     a game from the starting position, two players or against the computer
 *  - Puzzles:  "win in N" puzzles generated from the solved table (or built in the Analyzer)
 *  - Analyzer: any position, every move scored with perfect play, move tree, position setup
 *
 * Pieces move by dragging and dropping, or by clicking a piece and then a highlighted square.
 * Squares are numbered 1-16 from the top left; on screen they are labelled A4 (top left) to D1 (bottom right).
 */
public class GameGUI extends JFrame {

    // ---------- Look ----------
    static final Color BG = new Color(246, 244, 239);
    static final Color LIGHT_SQ = new Color(238, 231, 216);
    static final Color DARK_SQ = new Color(218, 205, 180);
    static final Color FRAME = new Color(122, 100, 72);
    static final Color X_COLOR = new Color(198, 48, 43);
    static final Color O_COLOR = new Color(34, 88, 178);
    static final Color WIN = new Color(28, 135, 68);
    static final Color DRAW = new Color(110, 110, 110);
    static final Color LOSS = new Color(190, 48, 43);
    static final Color ACCENT = new Color(38, 58, 108);
    static final Font TITLE_FONT = new Font("SansSerif", Font.BOLD, 22);
    static final Font BIG_FONT = new Font("SansSerif", Font.BOLD, 18);
    static final Font BODY_FONT = new Font("SansSerif", Font.PLAIN, 14);
    static final Font BOLD_FONT = new Font("SansSerif", Font.BOLD, 14);
    static final Font SMALL_FONT = new Font("SansSerif", Font.PLAIN, 12);
    static final Font MONO_FONT = new Font("Monospaced", Font.PLAIN, 13);

    private Boards boards;
    /** The 4x4 board (always loaded) and the 5x5 board (loaded the first time a 5x5 screen is opened). */
    Rules.Four four;
    Rules.Five five;
    View v4, v5;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Random random = new Random();
    /** The computer picks among its best moves like a person would (Humanlike); off = any best move, at random. */
    boolean humanlike = true;
    private final List<JCheckBox> humanBoxes = new ArrayList<>();

    /** A "Computer plays like a person" box; every copy (Play and Puzzles screens) shows and sets the same choice. */
    JCheckBox humanBox() {
        JCheckBox b = new JCheckBox("Computer plays like a person", humanlike);
        b.setOpaque(false);
        b.setToolTipText("<html>The computer still only plays best moves (it never gives away a result),<br>"
                + "but picks among them like a person: when losing, the one whose win is hardest to find;<br>"
                + "when winning, the most forcing. The Analyzer's \"Why this move\" tab explains each choice.</html>");
        b.addActionListener(e -> {
            humanlike = b.isSelected();
            for (JCheckBox o : humanBoxes) if (o != b) o.setSelected(humanlike);
        });
        humanBoxes.add(b);
        return b;
    }
    PlayScreen playScreen;
    PuzzleScreen puzzleScreen;
    AnalyzerScreen analyzerScreen;
    PuzzleScreen puzzle5Screen;
    AnalyzerScreen analyzer5Screen;
    Play3DScreen play7x7Screen;
    DuelScreen duelScreen;

    public GameGUI() {
        super("4x4 Three in a Row");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        cardPanel.add(createLoadingScreen(), "Loading");
        add(cardPanel);
        setSize(1100, 740);
        setMinimumSize(new Dimension(940, 640));
        setLocationRelativeTo(null);
        setVisible(true);

        // Loading the saved positions (or solving them, the first time) happens off the UI thread so the window stays responsive
        new SwingWorker<Boards, Void>() {
            @Override
            protected Boards doInBackground() {
                Boards b = new Boards();
                five = loadFive();
                return b;
            }

            @Override
            protected void done() {
                try {
                    boards = get();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(GameGUI.this, "Could not build the position table:\n" + ex,
                            "Error", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                buildScreens();
            }
        }.execute();
    }

    /** Builds the screens around an already solved table (used by tests). */
    GameGUI(Boards solved) {
        super("4x4 Three in a Row");
        boards = solved;
        five = loadFive();
        add(cardPanel);
        setSize(1100, 740);
        buildScreens();
    }

    private void buildScreens() {
        four = new Rules.Four(boards);
        v4 = new View(four);
        playScreen = new PlayScreen();
        puzzleScreen = new PuzzleScreen(v4, "Puzzles", "Find the fastest forced win. The computer defends as long as it can.");
        analyzerScreen = new AnalyzerScreen(v4, "Analyzer", "Every move is scored with perfect play. Results count the winner's moves.");
        puzzleScreen.analyzer = analyzerScreen;
        analyzerScreen.puzzles = puzzleScreen;
        if (five != null) {
            v5 = new View(five);
            puzzle5Screen = new PuzzleScreen(v5, "5x5 Puzzles", "5x5 board, 6 pieces each. Find the fastest forced win; "
                    + "the computer defends as long as it can.");
            analyzer5Screen = new AnalyzerScreen(v5, "5x5 Analyzer", "5x5 board, 6 pieces each. Every move is scored with perfect play.");
            puzzle5Screen.analyzer = analyzer5Screen;
            analyzer5Screen.puzzles = puzzle5Screen;
            cardPanel.add(puzzle5Screen, "5x5 Puzzles");
            cardPanel.add(analyzer5Screen, "5x5 Analyzer");
        }
        cardPanel.add(createHomeScreen(), "Home");
        cardPanel.add(playScreen, "Play");
        cardPanel.add(puzzleScreen, "Puzzles");
        cardPanel.add(analyzerScreen, "Analyzer");
        play7x7Screen = new Play3DScreen(Game3D.GRID7, header("7x7",
                "X against O on a 7x7 board. Four in a row wins."));
        cardPanel.add(play7x7Screen, "7x7");
        duelScreen = new DuelScreen(this, boards, header("Duel",
                "Two players, two devices: take turns attacking and defending puzzles against the clock."));
        cardPanel.add(duelScreen, "Duel");
        showScreen("Home");
    }

    void showScreen(String name) {
        if ((name.equals("5x5 Puzzles") || name.equals("5x5 Analyzer")) && five == null) {
            JOptionPane.showMessageDialog(this, "The solved 5x5 file (" + Rules.Five.FILE_NAME + ") wasn't found.\n\n"
                    + "It belongs in the project folder (it's in the repository). To rebuild it:\n"
                    + "    clang -O3 -o solver/solve solver/solve.c -lz\n"
                    + "    solver/solve 5 6 - wins=" + Rules.Five.FILE_NAME, "5x5", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (name.equals("Puzzles") && puzzleScreen.startBoard == -1) {
            puzzleScreen.newPuzzle();
        }
        if (name.equals("5x5 Puzzles") && puzzle5Screen.startBoard == -1) {
            puzzle5Screen.newPuzzle();
        }
        if (name.equals("Duel")) duelScreen.opened();
        cards.show(cardPanel, name);
    }

    // =====================================================================
    // Game helpers. View does the work for any board (4x4 or 5x5); the int versions below are the 4x4 ones that
    // the Play and Duel screens use.
    // =====================================================================

    /** Square number (1-16, top left = 1) to its label on the 4x4 board, e.g. 1 -> "A4", 16 -> "D1". */
    static String sq(int square) {
        return "" + (char) ('A' + (square - 1) % 4) + (4 - (square - 1) / 4);
    }

    static String side(int turn) {
        return turn == 0 ? "X" : "O";
    }

    static Color sideColor(int turn) {
        return turn == 0 ? X_COLOR : O_COLOR;
    }

    /*
     * Swapped display: a purely visual option that shows X as O and O as X (letter, shape and colour), e.g. so a
     * player always sees themselves as the same symbol. The game itself never changes. Every "swap" parameter below
     * means: show the real side 0 (X) as O, and side 1 (O) as X.
     */
    static String side(int turn, boolean swap) {
        return side(swap ? 1 - turn : turn);
    }

    static Color sideColor(int turn, boolean swap) {
        return sideColor(swap ? 1 - turn : turn);
    }

    /** One legal move, scored for the side making it. */
    static class MoveEval {
        long next;
        int from, to;
        int kind;   // 1 = wins, 0 = draws, -1 = loses (for the side making the move)
        int moves;  // winner's moves until three in a row, counting this move if it is the mover's
        int plies;  // total moves by both sides until the game ends
        boolean endsGame;

        int score() {
            return kind == 1 ? 1000 - plies : kind == 0 ? 0 : -1000 + plies;
        }

        String resultLabel() {
            if (kind == 1) return endsGame ? "Wins now" : "Win in " + moves;
            if (kind == 0) return "Draw";
            return "Loss in " + moves;
        }

        Color color() {
            return kind == 1 ? WIN : kind == 0 ? DRAW : LOSS;
        }
    }

    /** Everything the screens need to know about positions on one board, worked out from its solved table. */
    class View {
        final Rules r;

        View(Rules r) {
            this.r = r;
        }

        String sq(int square) {
            return r.sq(square);
        }

        int ownerOf(long board, int square) {
            return r.ownerOf(board, square);
        }

        Set<Integer> legalTargets(long board, int square) {
            Set<Integer> result = new LinkedHashSet<>();
            for (int t : r.neighbours(square)) if (r.ownerOf(board, t) < 0) result.add(t);
            return result;
        }

        Set<Integer> emptySquares(long board) {
            Set<Integer> result = new LinkedHashSet<>();
            for (int s = 1; s <= r.squares(); s++) if (r.ownerOf(board, s) < 0) result.add(s);
            return result;
        }

        /** Squares that are part of a completed line of three. */
        Set<Integer> winningSquares(long board) {
            Set<Integer> result = new HashSet<>();
            for (int[] line : r.lines) {
                int a = r.ownerOf(board, line[0]);
                if (a >= 0 && a == r.ownerOf(board, line[1]) && a == r.ownerOf(board, line[2])) {
                    for (int s : line) result.add(s);
                }
            }
            return result;
        }

        /**
         * True for positions that can't come up in a game: both sides have three in a row, or the side to move
         * already has (the game would have ended before the other side moved).
         */
        boolean impossible(long board) {
            int status = r.lineStatus(board);
            return status == 3 || (status != 0 && status - 1 == r.turn(board));
        }

        /** Why the game is over at this position, or null if it isn't. */
        String gameOverText(long board, boolean swap) {
            int status = r.lineStatus(board);
            if (status == 3) return "Both sides have three in a row: an impossible position";
            if (status == 1 || status == 2) {
                String w = side(status - 1, swap);
                if (status - 1 == r.turn(board)) {
                    return w + " has three in a row but it's " + w + "'s turn: an impossible position (the game would already have ended)";
                }
                return w + " has three in a row \u2014 " + w + " wins!";
            }
            if (r.moves(board).length == 0) return side(r.turn(board), swap) + " has no legal moves \u2014 it's a draw.";
            return null;
        }

        /** The result with perfect play, e.g. "X wins in 3 moves". Moves are counted for the winner. */
        String resultText(long board, boolean swap) {
            String over = gameOverText(board, swap);
            if (over != null) return over;
            int result = r.result(board);
            if (result == 0) return "Draw with best play";
            int moves = (r.distance(board) + 1) / 2;
            return side(result - 1, swap) + " wins in " + moves + (moves == 1 ? " move" : " moves");
        }

        Color resultColor(long board, boolean swap) {
            int result = r.result(board);
            if (result == 1 || result == 2) return sideColor(result - 1, swap);
            return DRAW;
        }

        String moveText(long board, long next, boolean swap) {
            int[] m = r.moveBetween(board, next);
            return side(r.turn(board), swap) + " " + sq(m[0]) + "-" + sq(m[1]);
        }

        MoveEval evalMove(long board, long next) {
            MoveEval m = new MoveEval();
            m.next = next;
            int[] mv = r.moveBetween(board, next);
            m.from = mv[0];
            m.to = mv[1];
            int mover = r.turn(board);
            int result = r.result(next);
            m.plies = r.distance(next) + 1;
            m.endsGame = gameOverText(next, false) != null;
            if (result == mover + 1) {
                m.kind = 1;
                m.moves = (m.plies + 1) / 2;
            } else if (result == 0) {
                m.kind = 0;
            } else {
                m.kind = -1;
                m.moves = m.plies / 2;
            }
            return m;
        }

        /** Every legal move, best first. Empty if the game is over. */
        List<MoveEval> evaluateMoves(long board) {
            List<MoveEval> list = new ArrayList<>();
            if (gameOverText(board, false) != null) return list;
            for (long next : r.moves(board)) list.add(evalMove(board, next));
            list.sort((a, b) -> b.score() != a.score() ? b.score() - a.score() : a.from != b.from ? a.from - b.from : a.to - b.to);
            return list;
        }

        /** Best move with perfect play: fastest win, else a draw, else the slowest loss. Returns -1 if none. */
        long bestMove(long board, boolean randomTieBreak) {
            List<MoveEval> evals = evaluateMoves(board);
            if (evals.isEmpty()) return -1;
            int best = evals.get(0).score();
            List<Long> ties = new ArrayList<>();
            for (MoveEval e : evals) if (e.score() == best) ties.add(e.next);
            return randomTieBreak ? ties.get(random.nextInt(ties.size())) : ties.get(0);
        }

        /** The computer's move: a humanlike pick among the best moves, or any best move at random. */
        long computerMove(long board) {
            if (!humanlike) return bestMove(board, true);
            long m = Humanlike.choose(r, board, random).move;
            return m == -1 ? bestMove(board, true) : m;
        }

        /** The best line from this position (capped for drawn positions, which never end). */
        List<Long> principalVariation(long board, int maxPlies) {
            List<Long> line = new ArrayList<>();
            long b = board;
            while (line.size() < maxPlies && gameOverText(b, false) == null) {
                b = bestMove(b, false);
                line.add(b);
            }
            return line;
        }

        String lineText(long start, List<Long> line, boolean swap) {
            StringBuilder sb = new StringBuilder();
            long prev = start;
            for (int i = 0; i < line.size(); i++) {
                if (i > 0) sb.append(i % 2 == 0 ? "\n" : "    ");
                sb.append(moveText(prev, line.get(i), swap));
                prev = line.get(i);
            }
            return sb.toString();
        }

        /** Moves that keep the fastest win (puzzle solutions). */
        List<MoveEval> optimalWinningMoves(long board) {
            List<MoveEval> result = new ArrayList<>();
            int mover = r.turn(board);
            if (r.result(board) != mover + 1 || gameOverText(board, false) != null) return result;
            int need = r.distance(board) - 1;
            for (MoveEval e : evaluateMoves(board)) {
                if (e.kind == 1 && r.distance(e.next) == need) result.add(e);
            }
            return result;
        }

        String piecesText(long board) {
            int[] p = r.pieces(board);
            StringBuilder sb = new StringBuilder("X:");
            for (int i = 0; i < r.p; i++) sb.append(' ').append(sq(p[i]));
            sb.append("   O:");
            for (int i = r.p; i < 2 * r.p; i++) sb.append(' ').append(sq(p[i]));
            return sb.toString();
        }

        /** "Board 123" on 4x4; on 5x5 the number of the position's symmetry class. */
        String numberText(long board) {
            return (r.n == 4 ? "Board " : "Position ") + r.number(board);
        }
    }

    // ---- 4x4 versions (board numbers as ints), used by the Play and Duel screens ----
    int ownerOf(int board, int square) {
        return v4.ownerOf(board, square);
    }

    Set<Integer> legalTargets(int board, int square) {
        return v4.legalTargets(board, square);
    }

    Set<Integer> winningSquares(int board) {
        return v4.winningSquares(board);
    }

    String gameOverText(int board) {
        return v4.gameOverText(board, false);
    }

    String gameOverText(int board, boolean swap) {
        return v4.gameOverText(board, swap);
    }

    String resultText(int board) {
        return v4.resultText(board, false);
    }

    String resultText(int board, boolean swap) {
        return v4.resultText(board, swap);
    }

    Color resultColor(int board) {
        return v4.resultColor(board, false);
    }

    Color resultColor(int board, boolean swap) {
        return v4.resultColor(board, swap);
    }

    String moveText(int board, int next) {
        return v4.moveText(board, next, false);
    }

    String moveText(int board, int next, boolean swap) {
        return v4.moveText(board, next, swap);
    }

    List<MoveEval> evaluateMoves(int board) {
        return v4.evaluateMoves(board);
    }

    int bestMove(int board, boolean randomTieBreak) {
        return (int) v4.bestMove(board, randomTieBreak);
    }

    // =====================================================================
    // Export and import (file format in Exports.java)
    // =====================================================================

    /** The position as shown on screen: the stored one, with X and O swapped back if the display swaps them. */
    static long shownOf(Rules r, long stored, boolean swap) {
        return swap ? r.swapColors(stored) : stored;
    }

    /**
     * The stored position for pieces as shown with this side to move: if the parity gives the other side the move,
     * X and O are swapped (and should then be shown swapped).
     */
    static long storedOf(Rules r, int[] pieces, int toMove) {
        long shown = r.fromPieces(pieces);
        return r.turn(shown) == toMove ? shown : r.swapColors(shown);
    }

    /** Asks "start only or everything?" Returns 0 (start only), 1 (everything) or -1 (cancelled). */
    static int askHowMuch(Component parent, String what, String everything) {
        Object[] options = {"Starting position only", everything, "Cancel"};
        int c = JOptionPane.showOptionDialog(parent, "What should the exported " + what + " include?", "Export",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
        return c == 0 || c == 1 ? c : -1;
    }

    /** Saves text to a file the player picks. */
    void saveText(Component parent, String suggestedName, String text) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new File(suggestedName));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file), java.nio.charset.StandardCharsets.UTF_8)) {
            w.write(text);
            JOptionPane.showMessageDialog(parent, "Saved to\n" + file.getAbsolutePath(), "Export", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(parent, "Could not save: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Opens an exported file and shows it where it belongs: Puzzles, Analyzer or Play (duels open in the Analyzer). */
    void importFile(Component parent) {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        try {
            String text = new String(java.nio.file.Files.readAllBytes(chooser.getSelectedFile().toPath()), java.nio.charset.StandardCharsets.UTF_8);
            openDoc(parent, Exports.parse(text));
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(parent, "Could not read the file: " + ex.getMessage(), "Import", JOptionPane.ERROR_MESSAGE);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            JOptionPane.showMessageDialog(parent, ex.getMessage(), "Import", JOptionPane.WARNING_MESSAGE);
        }
    }

    void openDoc(Component parent, Exports.Doc d) {
        if (d.size == 5 && five == null) throw new IllegalStateException("This is a 5x5 file, but the 5x5 file (" + Rules.Five.FILE_NAME + ") isn't here.");
        if (d.type.equals("duel match")) {
            if (d.minigames.isEmpty()) throw new IllegalArgumentException("The match file has no minigames.");
            String[] names = new String[d.minigames.size()];
            for (int i = 0; i < names.length; i++) names[i] = d.minigames.get(i).heading;
            Object pick = JOptionPane.showInputDialog(parent, "Which minigame should open in the Analyzer?", "Import duel match",
                    JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
            if (pick == null) return;
            openDoc(parent, d.minigames.get(Arrays.asList(names).indexOf(pick)));
            return;
        }
        if (d.pieces == null || d.toMove < 0) throw new IllegalArgumentException("The file has no position (\"Pieces\" and \"To move\" lines).");
        switch (d.type) {
            case "puzzle": {
                PuzzleScreen ps = d.size == 5 ? puzzle5Screen : puzzleScreen;
                ps.importDoc(d);
                showScreen(ps.screenName);
                break;
            }
            case "game":
                if (d.size != 4) throw new IllegalArgumentException("Games are only played on 4x4.");
                playScreen.importDoc(d);
                showScreen("Play");
                break;
            case "analyzer":
            case "duel minigame": {
                AnalyzerScreen an = d.size == 5 ? analyzer5Screen : analyzerScreen;
                an.importDoc(d);
                showScreen(an.screenName);
                break;
            }
            default:
                throw new IllegalArgumentException("Unknown kind of export: \"" + d.type + "\".");
        }
    }

    /** Replays the main line of moves (from the start, following the first move each time) on a stored position. */
    static List<Long> mainLine(Rules r, long start, Exports.Doc d) {
        List<Long> line = new ArrayList<>();
        line.add(start);
        int last = -1;
        long pos = start;
        for (int i = 0; i < d.moves.size(); i++) {
            Exports.Move m = d.moves.get(i);
            if (m.parent != last) continue;
            pos = legalMove(r, pos, m.from, m.to);
            line.add(pos);
            last = i;
        }
        return line;
    }

    /** The position after this move, or IllegalArgumentException if it isn't legal there. */
    static long legalMove(Rules r, long pos, int from, int to) {
        long next = r.apply(pos, from, to);
        for (long m : r.moves(pos)) if (m == next) return next;
        throw new IllegalArgumentException("The move " + r.sq(from) + "-" + r.sq(to) + " in the file isn't legal in its position.");
    }

    // =====================================================================
    // Shared UI pieces
    // =====================================================================

    private JPanel createLoadingScreen() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("4x4 Three in a Row");
        title.setFont(new Font("SansSerif", Font.BOLD, 32));
        title.setForeground(ACCENT);
        title.setAlignmentX(CENTER_ALIGNMENT);
        JLabel msg = new JLabel("Loading the 900,900 solved positions\u2026");
        msg.setFont(BODY_FONT);
        msg.setAlignmentX(CENTER_ALIGNMENT);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        bar.setMaximumSize(new Dimension(320, 18));
        bar.setAlignmentX(CENTER_ALIGNMENT);
        box.add(title);
        box.add(Box.createVerticalStrut(18));
        box.add(msg);
        box.add(Box.createVerticalStrut(12));
        box.add(bar);
        panel.add(box);
        return panel;
    }

    /** The solved 5x5 file (a few MB), or null if it isn't there or can't be read (5x5 screens then explain). */
    static Rules.Five loadFive() {
        File f = Rules.Five.find();
        if (f == null) return null;
        try {
            return new Rules.Five(f, null);
        } catch (IOException ex) {
            System.err.println("Could not read " + f + ": " + ex.getMessage());
            return null;
        }
    }

    private JPanel createHomeScreen() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG);
        panel.setBorder(new EmptyBorder(40, 60, 30, 60));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("4x4 Three in a Row");
        title.setFont(new Font("SansSerif", Font.BOLD, 36));
        title.setForeground(ACCENT);
        title.setAlignmentX(CENTER_ALIGNMENT);
        title.setHorizontalAlignment(SwingConstants.CENTER);
        JLabel rules = new JLabel("<html><div style='text-align:center;width:620px'>Each side has four pieces. On your turn, move one of your "
                + "pieces one square up, down, left or right into an empty square. Get three in a row (across, down or diagonally) to win. "
                + "If the side to move has no legal move, the game is a draw.</div></html>");
        rules.setFont(BODY_FONT);
        rules.setAlignmentX(CENTER_ALIGNMENT);
        rules.setHorizontalAlignment(SwingConstants.CENTER);
        top.add(title);
        top.add(Box.createVerticalStrut(12));
        top.add(rules);
        panel.add(top, BorderLayout.NORTH);

        // Top row: the 4x4 board. Bottom row: the 5x5 board and the 7x7 game.
        JPanel boardRow = new JPanel(new GridLayout(1, 4, 20, 0));
        boardRow.setOpaque(false);
        boardRow.setPreferredSize(new Dimension(960, 170));      // must fit the window (1100 wide, minus margins)
        boardRow.add(menuCard("Play", "Play a game from the starting position, against a friend or the computer.",
                new Color(38, 78, 140), () -> showScreen("Play")));
        boardRow.add(menuCard("Puzzles", "Solve \"win in N moves\" puzzles from the solved game. Export and import them.",
                new Color(46, 110, 92), () -> showScreen("Puzzles")));
        boardRow.add(menuCard("Analyzer", "Set up any position and see the result of every move with perfect play.",
                new Color(120, 70, 40), () -> showScreen("Analyzer")));
        boardRow.add(menuCard("Duel", "Two players on two devices take turns attacking and defending timed puzzles.",
                new Color(170, 90, 30), () -> showScreen("Duel")));
        JPanel cubeRow = new JPanel(new GridLayout(1, 3, 20, 0));
        cubeRow.setOpaque(false);
        cubeRow.setPreferredSize(new Dimension(720, 170));
        cubeRow.add(menuCard("5x5 Puzzles", "6 pieces each on a 5x5 board: forced-win puzzles from the solved game.",
                new Color(46, 120, 60), () -> showScreen("5x5 Puzzles")));
        cubeRow.add(menuCard("5x5 Analyzer", "Place any 5x5 position and see every move scored with perfect play.",
                new Color(140, 96, 30), () -> showScreen("5x5 Analyzer")));
        cubeRow.add(menuCard("7x7", "A bigger flat board: X against O, four in a row wins. With a look-ahead solver.",
                new Color(40, 110, 130), () -> showScreen("7x7")));
        JPanel centered = new JPanel(new GridBagLayout());
        centered.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.insets = new Insets(10, 0, 10, 0);
        centered.add(boardRow, gc);
        centered.add(cubeRow, gc);
        panel.add(centered, BorderLayout.CENTER);

        JLabel footer = new JLabel("From the starting position: " + resultText(boards.getStartBoard()).toLowerCase()
                + ". All 900,900 positions are solved.", SwingConstants.CENTER);
        footer.setFont(SMALL_FONT);
        footer.setForeground(DRAW);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JButton menuCard(String title, String description, Color color, Runnable action) {
        JButton button = new JButton("<html><div style='text-align:center'><span style='font-size:20pt'><b>" + title
                + "</b></span><br><br><span style='font-size:11pt'>" + description + "</span></div></html>");
        button.setForeground(Color.WHITE);
        button.setBackground(color);
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(20, 20, 20, 20));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addActionListener(e -> action.run());
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                button.setBackground(color.brighter());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                button.setBackground(color);
            }
        });
        return button;
    }

    /** Title bar with screen navigation, used at the top of every screen. */
    private JPanel header(String title, String subtitle) {
        JPanel panel = new JPanel(new BorderLayout(10, 0));
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(220, 215, 205)),
                new EmptyBorder(10, 16, 10, 16)));
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(TITLE_FONT);
        t.setForeground(ACCENT);
        JLabel s = new JLabel(subtitle);
        s.setFont(SMALL_FONT);
        s.setForeground(DRAW);
        text.add(t);
        text.add(s);
        panel.add(text, BorderLayout.CENTER);
        JPanel nav = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        nav.setOpaque(false);
        for (String name : new String[]{"Home", "Play", "Puzzles", "Analyzer", "Duel", "5x5 Puzzles", "5x5 Analyzer", "7x7"}) {
            JButton b = new JButton(name);
            b.setFocusPainted(false);
            b.setMargin(new Insets(2, 6, 2, 6));
            b.setFont(SMALL_FONT);
            b.setEnabled(!name.equals(title));
            b.addActionListener(e -> showScreen(name));
            nav.add(b);
        }
        panel.add(nav, BorderLayout.EAST);
        return panel;
    }

    /** A small heading above its content, with no box around it. */
    static JPanel section(String title, JComponent content) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);
        JLabel heading = new JLabel(title);
        heading.setFont(BOLD_FONT);
        heading.setForeground(ACCENT);
        panel.add(heading, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        panel.setBorder(new EmptyBorder(4, 0, 2, 0));
        return panel;
    }

    static JLabel wrapLabel(Font font) {
        JLabel label = new JLabel(" ");
        label.setFont(font);
        return label;
    }

    static void setWrapped(JLabel label, String text, Color color) {
        label.setText("<html><div style='width:255px'>" + text.replace("&", "&amp;").replace("<", "&lt;")
                .replace("  ", "&nbsp;&nbsp;").replace("\n", "<br>") + "</div></html>");
        label.setForeground(color);
    }

    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    static JPanel sidePanel() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(12, 4, 12, 16));
        panel.setPreferredSize(new Dimension(380, 10));
        return panel;
    }

    static void addRow(JPanel parent, JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        // Labels keep their own (changing) preferred height; fixed-height rows must not stretch vertically
        if (!(c instanceof JLabel) && !(c instanceof JScrollPane)) {
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        }
        parent.add(c);
        parent.add(Box.createVerticalStrut(8));
    }

    // =====================================================================
    // Board component with drag-and-drop and click-to-move
    // =====================================================================

    interface BoardController {
        /** May the piece on this square be picked up? */
        boolean canPick(int square);

        /** Squares the piece on this square may move to. */
        Set<Integer> targets(int square);

        /** A piece was moved (always one of the targets). */
        void moved(int from, int to);

        /** A click on a square, before anything else happens. Return true if it was used (e.g. placing pieces). */
        default boolean clicked(int square) {
            return false;
        }

        /** Optional colour for a target square (e.g. by evaluation). */
        default Color targetColor(int from, int to) {
            return null;
        }
    }

    class BoardPanel extends JPanel {
        /** The board this panel shows (4x4 unless a 5x5 screen sets it). */
        View view = v4;
        private long board = -1;
        /** Placing pieces by hand: these squares are drawn instead of the position (null when not placing). */
        Set<Integer> placeX, placeO;
        private BoardController controller;
        private int selected = -1;
        private Set<Integer> targets = Collections.emptySet();
        private int pressSquare = -1;
        private Point pressPoint;
        private Point dragPoint;
        private boolean dragging;
        private boolean deselectOnRelease;
        private int hoverSquare = -1;
        int[] lastMove;
        int[] arrow;
        /** Purely visual: draw X pieces as O and O pieces as X (shape and colour). */
        boolean swapSymbols;
        Color arrowColor = new Color(28, 135, 68, 170);
        int[] badMove;
        Set<Integer> highlight = Collections.emptySet();
        Set<Integer> winLine = Collections.emptySet();

        BoardPanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(500, 500));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    press(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    drag(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    release(e);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    hover(e.getPoint());
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        void setController(BoardController controller) {
            this.controller = controller;
        }

        void setBoard(long board) {
            this.board = board;
            clearSelection();
        }

        void clearSelection() {
            selected = -1;
            targets = Collections.emptySet();
            pressSquare = -1;
            dragging = false;
            dragPoint = null;
            repaint();
        }

        // ----- geometry -----
        private int labelMargin() {
            return 24;
        }

        private int n() {
            return view.r.n;
        }

        private boolean placing() {
            return placeX != null;
        }

        private int cell() {
            int size = Math.min(getWidth() - labelMargin() - 24, getHeight() - labelMargin() - 24);
            return Math.max(24, size / n());
        }

        private int originX() {
            return labelMargin() + (getWidth() - labelMargin() - n() * cell()) / 2;
        }

        private int originY() {
            return (getHeight() - labelMargin() - n() * cell()) / 2;
        }

        int squareAt(Point p) {
            int c = cell();
            int x = p.x - originX(), y = p.y - originY();
            if (x < 0 || y < 0 || x >= n() * c || y >= n() * c) return -1;
            return (y / c) * n() + (x / c) + 1;
        }

        Rectangle squareRect(int square) {
            int c = cell();
            return new Rectangle(originX() + ((square - 1) % n()) * c, originY() + ((square - 1) / n()) * c, c, c);
        }

        // ----- mouse -----
        private void press(MouseEvent e) {
            if (controller == null || !SwingUtilities.isLeftMouseButton(e)) return;
            int s = squareAt(e.getPoint());
            if (s != -1 && controller.clicked(s)) {
                clearSelection();
                return;
            }
            if (board < 0 || placing()) return;
            badMove = null;
            if (selected != -1 && targets.contains(s)) {
                int from = selected;
                clearSelection();
                controller.moved(from, s);
                return;
            }
            if (s != -1 && view.ownerOf(board, s) >= 0 && controller.canPick(s)) {
                deselectOnRelease = (s == selected);
                selected = s;
                targets = controller.targets(s);
                pressSquare = s;
                pressPoint = e.getPoint();
                dragging = false;
            } else {
                clearSelection();
            }
            repaint();
        }

        private void drag(MouseEvent e) {
            if (pressSquare == -1) return;
            if (!dragging && pressPoint.distance(e.getPoint()) > 4) {
                dragging = true;
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }
            dragPoint = e.getPoint();
            hoverSquare = squareAt(e.getPoint());
            repaint();
        }

        private void release(MouseEvent e) {
            if (pressSquare == -1) return;
            int from = pressSquare;
            pressSquare = -1;
            if (dragging) {
                dragging = false;
                dragPoint = null;
                int s = squareAt(e.getPoint());
                hover(e.getPoint());
                if (targets.contains(s)) {
                    clearSelection();
                    controller.moved(from, s);
                    return;
                }
                // Dropped somewhere illegal: the piece snaps back and stays selected
            } else if (deselectOnRelease) {
                clearSelection();
            }
            repaint();
        }

        private void hover(Point p) {
            int s = squareAt(p);
            hoverSquare = s;
            boolean active = controller != null && s != -1 && (placing()
                    || (board >= 0 && ((view.ownerOf(board, s) >= 0 && controller.canPick(s)) || targets.contains(s))));
            setCursor(Cursor.getPredefinedCursor(active ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        }

        // ----- painting -----
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int c = cell(), ox = originX(), oy = originY();

            g.setColor(new Color(0, 0, 0, 35));
            int n = n();
            g.fillRoundRect(ox - 7 + 4, oy - 7 + 4, n * c + 14, n * c + 14, 16, 16);
            g.setColor(FRAME);
            g.fillRoundRect(ox - 7, oy - 7, n * c + 14, n * c + 14, 16, 16);

            for (int s = 1; s <= n * n; s++) {
                Rectangle r = squareRect(s);
                int row = (s - 1) / n, col = (s - 1) % n;
                g.setColor((row + col) % 2 == 0 ? LIGHT_SQ : DARK_SQ);
                g.fillRect(r.x, r.y, r.width, r.height);
                if (lastMove != null && (lastMove[0] == s || lastMove[1] == s)) fill(g, r, new Color(255, 214, 10, 95));
                if (winLine.contains(s)) fill(g, r, new Color(40, 170, 80, 120));
                if (highlight.contains(s)) fill(g, r, new Color(70, 160, 255, 120));
                if (badMove != null && (badMove[0] == s || badMove[1] == s)) fill(g, r, new Color(230, 40, 40, 110));
            }

            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(new Color(90, 80, 65));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < n; i++) {
                String rank = String.valueOf(n - i);
                g.drawString(rank, ox - 14 - fm.stringWidth(rank), oy + i * c + c / 2 + fm.getAscent() / 2 - 2);
                String file = String.valueOf((char) ('A' + i));
                g.drawString(file, ox + i * c + c / 2 - fm.stringWidth(file) / 2, oy + n * c + 12 + fm.getAscent());
            }

            if (placing()) {                              // placing by hand: show the pieces exactly as placed
                for (int q : placeX) {
                    Rectangle r = squareRect(q);
                    drawPiece(g, 0, r.getCenterX(), r.getCenterY(), c, 1f);
                }
                for (int q : placeO) {
                    Rectangle r = squareRect(q);
                    drawPiece(g, 1, r.getCenterX(), r.getCenterY(), c, 1f);
                }
                if (arrow != null && board >= 0) drawArrow(g, arrow[0], arrow[1], arrowColor, c);
                g.dispose();
                return;
            }

            if (board < 0) {
                g.dispose();
                return;
            }

            if (selected != -1) {
                Rectangle r = squareRect(selected);
                g.setColor(new Color(255, 190, 0));
                g.setStroke(new BasicStroke(4f));
                g.drawRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4);
            }

            for (int t : targets) {
                Rectangle r = squareRect(t);
                Color col = controller.targetColor(selected, t);
                if (col == null) col = new Color(40, 120, 60);
                if (dragging && hoverSquare == t) {
                    g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 200));
                    g.setStroke(new BasicStroke(5f));
                    g.drawRect(r.x + 3, r.y + 3, r.width - 6, r.height - 6);
                } else {
                    g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 160));
                    int d = (int) (c * 0.28);
                    g.fillOval(r.x + (c - d) / 2, r.y + (c - d) / 2, d, d);
                }
            }

            int[] pieces = view.r.pieces(board);
            int pp = view.r.p;
            for (int i = 0; i < 2 * pp; i++) {
                Rectangle r = squareRect(pieces[i]);
                boolean lifted = dragging && pieces[i] == selected;
                drawPiece(g, (i < pp ? 0 : 1) ^ (swapSymbols ? 1 : 0), r.getCenterX(), r.getCenterY(), c, lifted ? 0.25f : 1f);
            }

            if (arrow != null) drawArrow(g, arrow[0], arrow[1], arrowColor, c);

            if (dragging && dragPoint != null && selected != -1) {
                drawPiece(g, view.ownerOf(board, selected) ^ (swapSymbols ? 1 : 0), dragPoint.x, dragPoint.y, c * 1.1, 0.95f);
            }
            g.dispose();
        }

        private void fill(Graphics2D g, Rectangle r, Color color) {
            g.setColor(color);
            g.fillRect(r.x, r.y, r.width, r.height);
        }

        private void drawPiece(Graphics2D g0, int type, double cx, double cy, double size, float alpha) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            float width = (float) (size * 0.13);
            g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int pass = 0; pass < 2; pass++) {
                double dx = pass == 0 ? 2 : 0;
                g.setColor(pass == 0 ? new Color(0, 0, 0, 45) : (type == 0 ? X_COLOR : O_COLOR));
                if (type == 0) {
                    double d = size * 0.25;
                    g.draw(new Line2D.Double(cx - d + dx, cy - d + dx, cx + d + dx, cy + d + dx));
                    g.draw(new Line2D.Double(cx - d + dx, cy + d + dx, cx + d + dx, cy - d + dx));
                } else {
                    double rad = size * 0.27;
                    g.draw(new java.awt.geom.Ellipse2D.Double(cx - rad + dx, cy - rad + dx, 2 * rad, 2 * rad));
                }
            }
            g.dispose();
        }

        private void drawArrow(Graphics2D g0, int from, int to, Color color, int c) {
            Graphics2D g = (Graphics2D) g0.create();
            Rectangle a = squareRect(from), b = squareRect(to);
            double x1 = a.getCenterX(), y1 = a.getCenterY(), x2 = b.getCenterX(), y2 = b.getCenterY();
            double angle = Math.atan2(y2 - y1, x2 - x1);
            double head = c * 0.24;
            double ex = x2 - Math.cos(angle) * head * 0.8, ey = y2 - Math.sin(angle) * head * 0.8;
            g.setColor(color);
            g.setStroke(new BasicStroke((float) (c * 0.09), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(x1, y1, ex, ey));
            Path2D tip = new Path2D.Double();
            tip.moveTo(x2, y2);
            tip.lineTo(x2 - Math.cos(angle - 0.5) * head, y2 - Math.sin(angle - 0.5) * head);
            tip.lineTo(x2 - Math.cos(angle + 0.5) * head, y2 - Math.sin(angle + 0.5) * head);
            tip.closePath();
            g.fill(tip);
            g.dispose();
        }
    }

    // =====================================================================
    // Play: a game from the starting position
    // =====================================================================

    class PlayScreen extends JPanel {
        final BoardPanel boardPanel = new BoardPanel();
        final List<Integer> history = new ArrayList<>();
        int index = 0;
        final JComboBox<String> opponent = new JComboBox<>(new String[]{
                "Two players", "Computer plays O (you are X)", "Computer plays X (you are O)"});
        final JLabel turnLabel = wrapLabel(BIG_FONT);
        final JLabel statusLabel = wrapLabel(BODY_FONT);
        final JLabel evalLabel = wrapLabel(BOLD_FONT);
        final JCheckBox showEval = new JCheckBox("Show who is winning (perfect play)");
        final JTextArea moveList = new JTextArea();
        final JButton undoButton = button("Undo", this::undo);
        final JButton redoButton = button("Redo", this::redo);
        javax.swing.Timer computerTimer;

        PlayScreen() {
            super(new BorderLayout());
            setBackground(BG);
            add(header("Play", "Drag a piece to an empty neighbouring square, or click a piece and then a highlighted square."),
                    BorderLayout.NORTH);
            boardPanel.setBorder(new EmptyBorder(10, 10, 10, 10));
            add(boardPanel, BorderLayout.CENTER);

            JPanel side = sidePanel();
            addRow(side, turnLabel);
            addRow(side, statusLabel);
            JPanel opp = new JPanel(new BorderLayout(6, 0));
            opp.setOpaque(false);
            JLabel oppLabel = new JLabel("Opponent:");
            oppLabel.setFont(BODY_FONT);
            opp.add(oppLabel, BorderLayout.WEST);
            opp.add(opponent, BorderLayout.CENTER);
            addRow(side, opp);
            JPanel buttons = new JPanel(new GridLayout(3, 2, 6, 6));
            buttons.setOpaque(false);
            buttons.add(button("New game", this::newGame));
            buttons.add(button("Analyze this game", this::analyze));
            buttons.add(undoButton);
            buttons.add(redoButton);
            buttons.add(button("Export game\u2026", this::export));
            buttons.add(button("Import\u2026", () -> importFile(this)));
            addRow(side, buttons);
            showEval.setOpaque(false);
            showEval.setFont(BODY_FONT);
            showEval.addActionListener(e -> refresh());
            addRow(side, showEval);
            JCheckBox human = humanBox();
            human.setFont(BODY_FONT);
            addRow(side, human);
            addRow(side, evalLabel);
            moveList.setEditable(false);
            moveList.setFont(MONO_FONT);
            moveList.setMargin(new Insets(6, 8, 6, 8));
            JScrollPane scroll = new JScrollPane(moveList);
            scroll.setPreferredSize(new Dimension(300, 240));
            side.add(sectionRow("Moves", scroll));
            add(side, BorderLayout.EAST);

            opponent.addActionListener(e -> {
                stopComputer();
                refresh();
                maybeComputerMove();
            });

            boardPanel.setController(new BoardController() {
                @Override
                public boolean canPick(int square) {
                    return !isOver() && !computerToMove() && ownerOf(current(), square) == boards.getTurn(current());
                }

                @Override
                public Set<Integer> targets(int square) {
                    return legalTargets(current(), square);
                }

                @Override
                public void moved(int from, int to) {
                    playMove(boards.applyMove(current(), from, to));
                }
            });
            newGame();
        }

        int current() {
            return history.get(index);
        }

        /** Exports the whole game: the start, every move, and which position is on screen. */
        void export() {
            saveText(this, "game-4x4.txt", exportText());
        }

        String exportText() {
            StringBuilder sb = new StringBuilder(Exports.header("game", 4));
            sb.append(Exports.position(four, history.get(0), four.turn(history.get(0))));
            sb.append("Opponent: ").append(opponent.getSelectedItem()).append('\n');
            String over = overText();
            if (over != null) sb.append("Result: ").append(over).append('\n');
            sb.append("Saved: whole history\n");
            if (history.size() > 1) {
                sb.append("Moves (\"*\" marks the position on screen):\n");
                for (int k = 1; k < history.size(); k++) {
                    int[] mv = boards.moveBetween(history.get(k - 1), history.get(k));
                    sb.append(Exports.moveLine(four, 0, false, k, boards.getTurn(history.get(k - 1)), mv[0], mv[1], k == index));
                }
            }
            return sb.toString();
        }

        /** Loads an exported game (or the main line of another export) as a two-player game. */
        void importDoc(Exports.Doc d) {
            long start = storedOf(four, d.pieces, d.toMove);
            List<Long> line = mainLine(four, start, d);
            stopComputer();
            opponent.setSelectedIndex(0);                 // so the computer doesn't move by itself in the loaded game
            history.clear();
            for (long b : line) history.add((int) b);
            int cur = d.currentMove();
            int depth = 0;
            for (int i = cur; i >= 0; i = d.moves.get(i).parent) depth++;
            index = Math.min(depth, history.size() - 1);
            refresh();
        }

        void newGame() {
            stopComputer();
            history.clear();
            history.add(boards.getStartBoard());
            index = 0;
            refresh();
            maybeComputerMove();
        }

        void playMove(int next) {
            stopComputer();
            while (history.size() > index + 1) history.remove(history.size() - 1);
            history.add(next);
            index++;
            refresh();
            maybeComputerMove();
        }

        boolean computerToMove() {
            int o = opponent.getSelectedIndex();
            if (o == 0) return false;
            int computerSide = (o == 1) ? 1 : 0;
            return boards.getTurn(current()) == computerSide;
        }

        int repetitions() {
            int count = 0;
            for (int i = 0; i <= index; i++) if (history.get(i) == current()) count++;
            return count;
        }

        String overText() {
            String text = gameOverText(current());
            if (text != null) return text;
            if (repetitions() >= 3) return "Draw \u2014 the same position came up three times.";
            return null;
        }

        boolean isOver() {
            return overText() != null;
        }

        void maybeComputerMove() {
            if (isOver() || !computerToMove()) return;
            computerTimer = new javax.swing.Timer(550, e -> {
                computerTimer = null;
                if (!isOver() && computerToMove()) playMove((int) v4.computerMove(current()));
            });
            computerTimer.setRepeats(false);
            computerTimer.start();
            refresh();
        }

        void stopComputer() {
            if (computerTimer != null) {
                computerTimer.stop();
                computerTimer = null;
            }
        }

        void undo() {
            stopComputer();
            if (index == 0) return;
            index--;
            while (index > 0 && computerToMove()) index--;
            refresh();
            maybeComputerMove();
        }

        void redo() {
            stopComputer();
            if (index >= history.size() - 1) return;
            index++;
            while (index < history.size() - 1 && computerToMove()) index++;
            refresh();
            maybeComputerMove();
        }

        void analyze() {
            stopComputer();
            List<Long> line = new ArrayList<>();
            for (int i = 0; i <= index; i++) line.add((long) history.get(i));
            analyzerScreen.loadLine(line, false);
            showScreen("Analyzer");
        }

        void refresh() {
            int b = current();
            boardPanel.setBoard(b);
            boardPanel.lastMove = index > 0 ? boards.moveBetween(history.get(index - 1), b) : null;
            boardPanel.winLine = winningSquares(b);
            String over = overText();
            int turn = boards.getTurn(b);
            if (over != null) {
                setWrapped(turnLabel, "Game over", ACCENT);
                setWrapped(statusLabel, over, ACCENT);
            } else {
                setWrapped(turnLabel, side(turn) + " to move", sideColor(turn));
                String who;
                if (computerToMove()) who = "Computer is thinking\u2026";
                else if (opponent.getSelectedIndex() == 0) who = side(turn) + ", pick up one of your pieces.";
                else who = "Your move.";
                setWrapped(statusLabel, who, Color.DARK_GRAY);
            }
            if (showEval.isSelected()) {
                setWrapped(evalLabel, resultText(b), resultColor(b));
            } else {
                evalLabel.setText(" ");
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i <= index; i++) {
                if (i % 2 == 1) sb.append(String.format("%3d. ", (i + 1) / 2));
                sb.append(String.format("%-10s", moveText(history.get(i - 1), history.get(i))));
                if (i % 2 == 0) sb.append('\n');
            }
            if (index == 0) sb.append("No moves yet. X moves first.");
            int ahead = history.size() - 1 - index;
            if (ahead > 0) sb.append("\n\n(").append(ahead).append(ahead == 1 ? " move" : " moves").append(" to redo)");
            moveList.setText(sb.toString());
            undoButton.setEnabled(index > 0);
            redoButton.setEnabled(index < history.size() - 1);
        }
    }

    static JPanel sectionRow(String title, JComponent content) {
        JPanel p = section(title, content);
        p.setAlignmentX(LEFT_ALIGNMENT);
        return p;
    }

    // =====================================================================
    // Puzzles
    // =====================================================================

    class PuzzleScreen extends JPanel {
        final View v;
        final Rules rules;
        final String screenName;
        /** The Analyzer for the same board ("Open in Analyzer"); set right after both are built. */
        AnalyzerScreen analyzer;
        final BoardPanel boardPanel = new BoardPanel();
        final JComboBox<String> lengthBox = new JComboBox<>();
        final JLabel titleLabel = wrapLabel(BIG_FONT);
        final JLabel infoLabel = wrapLabel(SMALL_FONT);
        final JLabel feedbackLabel = wrapLabel(BODY_FONT);
        final JLabel statsLabel = wrapLabel(SMALL_FONT);
        final JTextArea solutionArea = new JTextArea();
        final List<Integer> lengths = new ArrayList<>();
        long startBoard = -1;
        long current = -1;
        int solverSide;
        int length;
        int mistakes;
        boolean solved, revealed, waiting, custom;
        int solvedCount, attemptedCount;
        javax.swing.Timer replyTimer;
        /** Random-length mode: the length is drawn evenly from a range, then a puzzle of that length; it isn't shown. */
        final JCheckBox randomBox = new JCheckBox("Random length, hidden:");
        final JComboBox<Integer> loBox = new JComboBox<>();
        final JComboBox<Integer> hiBox = new JComboBox<>();
        /** The current puzzle's length is hidden (a random-length puzzle that isn't solved yet). */
        boolean hidden;
        /** Positions of the current attempt, from the puzzle's start: what "Open in Analyzer" steps back through. */
        final List<Long> line = new ArrayList<>();
        /** Puzzles shown, oldest first (at most HISTORY_MAX), and which one is on the board. */
        static final int HISTORY_MAX = 1024;
        final List<long[]> history = new ArrayList<>();   // {board, custom ? 1 : 0, hidden ? 1 : 0}
        int historyPos = -1;
        final JButton previousButton = button("< Prev", this::previousPuzzle);
        final JButton nextButton = button("Next >", this::nextPuzzle);
        /** Display only: show the side you solve for as its own symbol, always X, or always O. */
        final JComboBox<String> lookBox = new JComboBox<>(new String[]{"Default symbol", "Always X", "Always O"});
        /** Skip puzzles where only one first move doesn't let the computer make three in a row straight away. */
        final JCheckBox skipForcedBox = new JCheckBox("Skip puzzles with only one safe first move");
        /** The current puzzle is shown with X and O swapped (pieces, colours and text). */
        boolean swap;
        /** Wrong moves tried in this attempt: {before move number, from, to, kind (1 slower win, 0 draw, -1 loss)}. */
        final List<int[]> wrongTries = new ArrayList<>();

        PuzzleScreen(View view, String screenName, String subtitle) {
            super(new BorderLayout());
            v = view;
            rules = view.r;
            this.screenName = screenName;
            boardPanel.view = view;
            setBackground(BG);
            add(header(screenName, subtitle), BorderLayout.NORTH);

            for (int n : rules.puzzleLengths()) {
                lengths.add(n);
                lengthBox.addItem("Win in " + n + (n == 1 ? " move" : " moves") + "  (" + String.format("%,d", rules.puzzleCount(n)) + ")");
            }
            lengthBox.setSelectedIndex(Math.min(rules.n == 4 ? 2 : 1, lengthBox.getItemCount() - 1));
            lengthBox.addActionListener(e -> newPuzzle());
            for (int n : lengths) {
                loBox.addItem(n);
                hiBox.addItem(n);
            }
            loBox.setSelectedIndex(0);
            hiBox.setSelectedIndex(Math.min(2, hiBox.getItemCount() - 1));
            randomBox.setOpaque(false);
            randomBox.setToolTipText("First a length is drawn evenly from the range, then a puzzle of that length. "
                    + "The length isn't shown until you solve it.");
            randomBox.addActionListener(e -> {
                lengthBox.setEnabled(!randomBox.isSelected());
                newPuzzle();
            });
            loBox.addActionListener(e -> {
                if (randomBox.isSelected()) newPuzzle();
            });
            hiBox.addActionListener(e -> {
                if (randomBox.isSelected()) newPuzzle();
            });

            boardPanel.setBorder(new EmptyBorder(10, 10, 10, 10));
            add(boardPanel, BorderLayout.CENTER);

            JPanel side = sidePanel();
            JPanel settings = new JPanel();
            settings.setOpaque(false);
            settings.setLayout(new BoxLayout(settings, BoxLayout.Y_AXIS));
            lengthBox.setAlignmentX(LEFT_ALIGNMENT);
            lengthBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, lengthBox.getPreferredSize().height));
            settings.add(lengthBox);
            JPanel randomRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            randomRow.setOpaque(false);
            randomRow.add(randomBox);
            randomRow.add(loBox);
            randomRow.add(new JLabel("to"));
            randomRow.add(hiBox);
            randomRow.add(new JLabel("moves"));
            randomRow.setAlignmentX(LEFT_ALIGNMENT);
            randomRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, randomRow.getPreferredSize().height));
            settings.add(randomRow);
            JPanel lookRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            lookRow.setOpaque(false);
            lookRow.add(new JLabel("Show me as:"));
            lookRow.add(lookBox);
            lookBox.setToolTipText("Display only: the side you solve for is shown as this symbol (the computer gets the other).");
            lookBox.addActionListener(e -> applyLook());
            lookRow.setAlignmentX(LEFT_ALIGNMENT);
            lookRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, lookRow.getPreferredSize().height));
            settings.add(lookRow);
            skipForcedBox.setOpaque(false);
            skipForcedBox.setToolTipText("<html>A first move isn't safe if the computer can then make three in a row "
                    + "straight away.<br>With this on, puzzles where every first move but one is like that are skipped.</html>");
            skipForcedBox.addActionListener(e -> newPuzzle());
            skipForcedBox.setAlignmentX(LEFT_ALIGNMENT);
            settings.add(skipForcedBox);
            JCheckBox human = humanBox();
            human.setAlignmentX(LEFT_ALIGNMENT);
            settings.add(human);
            JPanel maker = sectionRow("Puzzle maker", settings);
            maker.setMaximumSize(new Dimension(Integer.MAX_VALUE, maker.getPreferredSize().height));
            side.add(maker);
            side.add(Box.createVerticalStrut(8));
            addRow(side, titleLabel);
            addRow(side, infoLabel);
            addRow(side, feedbackLabel);
            JPanel buttons = new JPanel(new GridLayout(4, 2, 6, 6));
            buttons.setOpaque(false);
            JPanel prevNext = new JPanel(new GridLayout(1, 2, 6, 0));
            prevNext.setOpaque(false);
            previousButton.setMargin(new Insets(2, 4, 2, 4));
            nextButton.setMargin(new Insets(2, 4, 2, 4));
            prevNext.add(previousButton);
            prevNext.add(nextButton);
            buttons.add(button("New puzzle", this::newPuzzle));
            buttons.add(prevNext);
            buttons.add(button("Restart", this::restart));
            buttons.add(button("Hint", this::hint));
            buttons.add(button("Show solution", this::showSolution));
            buttons.add(button("Open in Analyzer", this::openInAnalyzer));
            buttons.add(button("Export\u2026", this::export));
            buttons.add(button("Import\u2026", () -> importFile(this)));
            addRow(side, buttons);
            addRow(side, statsLabel);
            solutionArea.setEditable(false);
            solutionArea.setFont(MONO_FONT);
            solutionArea.setMargin(new Insets(6, 8, 6, 8));
            JScrollPane scroll = new JScrollPane(solutionArea);
            scroll.setPreferredSize(new Dimension(300, 150));
            side.add(sectionRow("Solution", scroll));
            add(side, BorderLayout.EAST);

            boardPanel.setController(new BoardController() {
                @Override
                public boolean canPick(int square) {
                    return current != -1 && !solved && !waiting && rules.turn(current) == solverSide
                            && v.ownerOf(current, square) == solverSide;
                }

                @Override
                public Set<Integer> targets(int square) {
                    return v.legalTargets(current, square);
                }

                @Override
                public void moved(int from, int to) {
                    attempt(from, to);
                }
            });
            updateStats();
        }

        int selectedLength() {
            int i = lengthBox.getSelectedIndex();
            return i < 0 ? 1 : lengths.get(i);
        }

        /** A random length from the range, each available length equally likely. */
        int randomLength() {
            int lo = (Integer) loBox.getSelectedItem(), hi = (Integer) hiBox.getSelectedItem();
            if (lo > hi) {
                int t = lo;
                lo = hi;
                hi = t;
            }
            List<Integer> choices = new ArrayList<>();
            for (int n : lengths) if (n >= lo && n <= hi) choices.add(n);
            return choices.get(random.nextInt(choices.size()));
        }

        void newPuzzle() {
            boolean randomLength = randomBox.isSelected();
            int n = randomLength ? randomLength() : selectedLength();
            long count = rules.puzzleCount(n);
            if (count == 0) {
                stopReply();
                startBoard = -1;
                current = -1;
                boardPanel.setBoard(-1);
                setWrapped(titleLabel, "No puzzles", ACCENT);
                setWrapped(infoLabel, "There are no puzzles of this length. Try another length.", DRAW);
                feedbackLabel.setText(" ");
                solutionArea.setText("");
                return;
            }
            long p = -1;
            for (int tries = 0; tries < (skipForcedBox.isSelected() ? 2000 : 1); tries++) {
                long k = (long) (random.nextDouble() * count);
                long q = rules.puzzle(n, Math.min(k, count - 1));
                if (p < 0) p = q;                         // if none qualifies (never seen), the first one drawn
                if (!skipForcedBox.isSelected() || rules.safeFirstMoves(q) >= 2) {
                    p = q;
                    break;
                }
            }
            load(rules.randomOrientation(p, random), false, randomLength);
        }

        /** Whether to swap X and O on screen so the solver shows as the chosen symbol. */
        boolean swapFor(int solver) {
            int choice = lookBox.getSelectedIndex();
            return choice == 1 ? solver != 0 : choice == 2 && solver != 1;
        }

        /** The "Show me as" choice changed: redraw the current puzzle without restarting it. */
        void applyLook() {
            if (current == -1) return;
            swap = swapFor(solverSide);
            boardPanel.swapSymbols = swap;
            boolean showLength = !hidden;
            setWrapped(titleLabel, showLength ? side(solverSide, swap) + " to move and win in " + length + (length == 1 ? " move" : " moves")
                    : side(solverSide, swap) + " to move and win (length hidden)", sideColor(solverSide, swap));
            if (solved) setWrapped(feedbackLabel, "Solved! " + v.gameOverText(current, swap) + "\nPress New puzzle for another.", WIN);
            else if (!waiting) setWrapped(feedbackLabel, "Your move.", Color.DARK_GRAY);
            if (!solutionArea.getText().isEmpty()) showSolution();
            boardPanel.repaint();
        }

        /** Goes back to the puzzle before this one (up to HISTORY_MAX are kept). */
        void previousPuzzle() {
            if (historyPos <= 0) return;
            historyPos--;
            long[] h = history.get(historyPos);
            show(h[0], h[1] == 1, h[2] == 1);
        }

        /** Goes forward again, to the puzzle after this one in the history (after using Previous puzzle). */
        void nextPuzzle() {
            if (historyPos < 0 || historyPos >= history.size() - 1) return;
            historyPos++;
            long[] h = history.get(historyPos);
            show(h[0], h[1] == 1, h[2] == 1);
        }

        /** Loads a position as a new puzzle (kept in the history). The side to move must be winning. */
        void load(long board, boolean isCustom) {
            load(board, isCustom, false);
        }

        void load(long board, boolean isCustom, boolean hideLength) {
            history.add(new long[]{board, isCustom ? 1 : 0, hideLength ? 1 : 0});
            if (history.size() > HISTORY_MAX) history.remove(0);
            historyPos = history.size() - 1;
            if (startBoard != board || isCustom != custom) attemptedCount++;
            show(board, isCustom, hideLength);
        }

        /** Puts a puzzle on the board, from its start. */
        void show(long board, boolean isCustom, boolean hideLength) {
            stopReply();
            startBoard = board;
            current = board;
            custom = isCustom;
            hidden = hideLength && !isCustom;
            line.clear();
            line.add(board);
            wrongTries.clear();
            previousButton.setEnabled(historyPos > 0);
            nextButton.setEnabled(historyPos >= 0 && historyPos < history.size() - 1);
            solverSide = rules.turn(board);
            swap = swapFor(solverSide);
            boardPanel.swapSymbols = swap;
            length = (rules.distance(board) + 1) / 2;
            mistakes = 0;
            solved = revealed = waiting = false;
            boardPanel.setBoard(board);
            boardPanel.lastMove = null;
            boardPanel.badMove = null;
            boardPanel.arrow = null;
            boardPanel.highlight = Collections.emptySet();
            boardPanel.winLine = Collections.emptySet();
            setWrapped(titleLabel, hidden ? side(solverSide, swap) + " to move and win (length hidden)"
                    : side(solverSide, swap) + " to move and win in " + length + (length == 1 ? " move" : " moves"), sideColor(solverSide, swap));
            String of = " \u2014 one of " + String.format("%,d", rules.puzzleCount(length)) + " of this length"
                    + (rules.n == 4 ? "" : " (turns and mirror images counted once)");
            setWrapped(infoLabel, custom ? "Custom puzzle (from the Analyzer or a file)"
                    : hidden ? "Random-length puzzle: find the fastest win. The length is shown once you solve it."
                    : v.numberText(board) + of, DRAW);
            setWrapped(feedbackLabel, "Your move. Find the fastest way to get three in a row.", Color.DARK_GRAY);
            solutionArea.setText("");
            updateStats();
        }

        void attempt(int from, int to) {
            long next = rules.apply(current, from, to);
            MoveEval eval = v.evalMove(current, next);
            int movesLeft = (rules.distance(current) + 1) / 2;
            boardPanel.highlight = Collections.emptySet();
            if (eval.kind == 1 && rules.distance(next) == rules.distance(current) - 1) {
                current = next;
                line.add(current);
                boardPanel.setBoard(current);
                boardPanel.lastMove = new int[]{from, to};
                boardPanel.winLine = v.winningSquares(current);
                if (v.gameOverText(current, false) != null) {
                    solved = true;
                    if (!revealed) solvedCount++;
                    String extra = mistakes == 0 ? "No mistakes!" : mistakes + (mistakes == 1 ? " wrong try." : " wrong tries.");
                    if (hidden) setWrapped(titleLabel, side(solverSide, swap) + " to move and win in " + length
                            + (length == 1 ? " move" : " moves"), sideColor(solverSide, swap));
                    setWrapped(feedbackLabel, "Solved! " + v.gameOverText(current, swap) + "\n" + extra
                            + (hidden ? "\nIt was a win in " + length + (length == 1 ? " move." : " moves.") : "")
                            + "\nPress New puzzle for another.", WIN);
                    hidden = false;
                    updateStats();
                    return;
                }
                waiting = true;
                setWrapped(feedbackLabel, "Correct! " + side(1 - solverSide, swap) + " is replying\u2026", WIN);
                replyTimer = new javax.swing.Timer(650, e -> {
                    replyTimer = null;
                    long reply = v.computerMove(current);
                    int[] mv = rules.moveBetween(current, reply);
                    current = reply;
                    line.add(current);
                    waiting = false;
                    boardPanel.setBoard(current);
                    boardPanel.lastMove = mv;
                    boardPanel.winLine = v.winningSquares(current);
                    int left = (rules.distance(current) + 1) / 2;
                    setWrapped(feedbackLabel, side(1 - solverSide, swap) + " played " + v.sq(mv[0]) + "-" + v.sq(mv[1])
                            + (hidden ? ". Your move." : ". Your move: win in " + left + (left == 1 ? " more move." : " more moves.")),
                            Color.DARK_GRAY);
                });
                replyTimer.setRepeats(false);
                replyTimer.start();
            } else {
                mistakes++;
                wrongTries.add(new int[]{line.size(), from, to, eval.kind});
                boardPanel.badMove = new int[]{from, to};
                String m = v.sq(from) + "-" + v.sq(to);
                String msg;
                if (eval.kind == 1) {
                    msg = hidden ? m + " still wins, but there's a faster win. Try again."
                            : m + " still wins, but takes " + eval.moves + " moves. There's a win in " + movesLeft + ". Try again.";
                } else if (eval.kind == 0) {
                    msg = m + " lets the win slip: the game would be a draw. Try again.";
                } else {
                    msg = m + " loses! " + side(1 - solverSide, swap) + " would win in " + eval.moves + ". Try again.";
                }
                setWrapped(feedbackLabel, msg, LOSS);
                boardPanel.repaint();
            }
        }

        void restart() {
            if (startBoard != -1) {
                show(startBoard, custom, hidden);
            }
        }

        void hint() {
            if (current == -1 || solved || waiting) return;
            Set<Integer> squares = new HashSet<>();
            for (MoveEval e : v.optimalWinningMoves(current)) squares.add(e.from);
            boardPanel.highlight = squares;
            setWrapped(feedbackLabel, squares.size() == 1 ? "Hint: move the highlighted piece."
                    : "Hint: move one of the highlighted pieces.", ACCENT);
            boardPanel.repaint();
        }

        void showSolution() {
            if (startBoard == -1) return;
            revealed = true;
            if (hidden) {                                 // the solution gives the length away anyway
                hidden = false;
                setWrapped(titleLabel, side(solverSide, swap) + " to move and win in " + length + (length == 1 ? " move" : " moves"),
                        sideColor(solverSide, swap));
            }
            StringBuilder sb = new StringBuilder();
            List<Long> pv = v.principalVariation(current, 64);
            sb.append(current == startBoard ? "From the start:\n" : "From here:\n");
            sb.append(v.lineText(current, pv, swap));
            List<MoveEval> firsts = v.optimalWinningMoves(current);
            if (firsts.size() > 1) {
                sb.append("\n\nOther moves that win just as fast:");
                for (int i = 1; i < firsts.size(); i++) sb.append("\n  ").append(v.moveText(current, firsts.get(i).next, swap));
            }
            solutionArea.setText(sb.toString());
            solutionArea.setCaretPosition(0);
            if (!firsts.isEmpty() && !waiting) {
                boardPanel.arrow = new int[]{firsts.get(0).from, firsts.get(0).to};
                boardPanel.repaint();
            }
        }

        /** Opens the Analyzer at the current position, with the moves from the puzzle's start to step back through. */
        void openInAnalyzer() {
            if (current == -1) return;
            if (line.isEmpty() || line.get(line.size() - 1) != current) analyzer.loadPosition(current, swap);
            else analyzer.loadLine(new ArrayList<>(line), swap);
            showScreen(analyzer.screenName);
        }

        /** Exports this puzzle: its starting position, or that plus the moves played and the wrong tries. */
        void export() {
            if (current == -1) return;
            int how = askHowMuch(this, "puzzle", "Whole history (moves and wrong tries)");
            if (how < 0) return;
            saveText(this, "puzzle-" + rules.name + "-" + rules.number(startBoard) + ".txt", exportText(how == 1));
        }

        String exportText(boolean whole) {
            int how = whole ? 1 : 0;
            StringBuilder sb = new StringBuilder(Exports.header("puzzle", rules.n));
            sb.append(Exports.position(rules, shownOf(rules, startBoard, swap), rules.turn(startBoard) ^ (swap ? 1 : 0)));
            sb.append("Win in: ").append(hidden ? "hidden" : length + (length == 1 ? " move" : " moves")).append('\n');
            sb.append("Saved: ").append(how == 0 ? "start only" : "whole history").append('\n');
            if (how == 1) {
                sb.append("Solved: ").append(solved ? "yes" : "no").append(revealed ? " (solution shown)" : "").append('\n');
                sb.append("Moves:\n");
                for (int k = 1; k < line.size(); k++) {
                    int[] mv = rules.moveBetween(line.get(k - 1), line.get(k));
                    sb.append(Exports.moveLine(rules, 0, false, k, rules.turn(line.get(k - 1)) ^ (swap ? 1 : 0), mv[0], mv[1], false));
                }
                if (!wrongTries.isEmpty()) {
                    sb.append("Wrong tries:\n");
                    int before = -1;
                    for (int[] w : wrongTries) {
                        String item = side(solverSide, swap) + " " + v.sq(w[1]) + "-" + v.sq(w[2])
                                + " (" + (w[3] == 1 ? "slower win" : w[3] == 0 ? "draw" : "loses") + ")";
                        if (w[0] != before) {
                            if (before != -1) sb.append('\n');
                            sb.append("Before move ").append(w[0]).append(": ").append(item);
                            before = w[0];
                        } else {
                            sb.append(", ").append(item);
                        }
                    }
                    sb.append('\n');
                }
            }
            return sb.toString();
        }

        /** Loads an exported puzzle; with its history, the moves are replayed and the wrong tries counted. */
        void importDoc(Exports.Doc d) {
            long start = storedOf(rules, d.pieces, d.toMove);
            if (rules.lineStatus(start) != 0 || rules.result(start) != rules.turn(start) + 1) {
                throw new IllegalArgumentException("That position isn't a puzzle: " + v.resultText(start, false) + ".");
            }
            List<Long> played = mainLine(rules, start, d);  // checks every move before anything changes
            load(start, true, false);
            if (d.startOnly || played.size() == 1) return;
            for (int k = 1; k < played.size(); k++) line.add(played.get(k));
            current = played.get(played.size() - 1);
            for (Exports.WrongTry w : d.wrong) wrongTries.add(new int[]{w.before, w.from, w.to, w.verdict.startsWith("slower") ? 1 : w.verdict.startsWith("draw") ? 0 : -1});
            mistakes = wrongTries.size();
            boardPanel.setBoard(current);
            boardPanel.lastMove = rules.moveBetween(played.get(played.size() - 2), current);
            boardPanel.winLine = v.winningSquares(current);
            if (v.gameOverText(current, false) != null) {
                solved = true;
                setWrapped(feedbackLabel, "Imported: solved. " + v.gameOverText(current, swap), WIN);
            } else if (rules.turn(current) != solverSide) {
                setWrapped(feedbackLabel, "Imported with " + (played.size() - 1) + " moves played. It's "
                        + side(1 - solverSide, swap) + "'s reply: press Restart to start over.", Color.DARK_GRAY);
                waiting = true;
                replyTimer = new javax.swing.Timer(650, e -> {
                    replyTimer = null;
                    long reply = v.computerMove(current);
                    boardPanel.lastMove = rules.moveBetween(current, reply);
                    current = reply;
                    line.add(current);
                    waiting = false;
                    boardPanel.setBoard(current);
                    boardPanel.winLine = v.winningSquares(current);
                    setWrapped(feedbackLabel, "Your move.", Color.DARK_GRAY);
                });
                replyTimer.setRepeats(false);
                replyTimer.start();
            } else {
                setWrapped(feedbackLabel, "Imported with " + (played.size() - 1) + " moves played and " + mistakes
                        + (mistakes == 1 ? " wrong try" : " wrong tries") + ". Your move.", Color.DARK_GRAY);
            }
        }

        void stopReply() {
            if (replyTimer != null) {
                replyTimer.stop();
                replyTimer = null;
            }
            waiting = false;
        }

        void updateStats() {
            setWrapped(statsLabel, "Solved without the solution: " + solvedCount + " of " + Math.max(attemptedCount, solvedCount), DRAW);
        }
    }

    class AnalyzerScreen extends JPanel {
        class Node {
            final long board;
            final Node parent;
            final int from, to;
            final List<Node> children = new ArrayList<>();
            Node lastChild;

            Node(long board, Node parent) {
                this.board = board;
                this.parent = parent;
                int[] mv = parent == null ? null : rules.moveBetween(parent.board, board);
                from = mv == null ? -1 : mv[0];
                to = mv == null ? -1 : mv[1];
            }

            int depth() {
                return parent == null ? 0 : parent.depth() + 1;
            }
        }

        final View v;
        final Rules rules;
        final String screenName;
        /** The Puzzles screen for the same board ("Practice as puzzle"); set right after both are built. */
        PuzzleScreen puzzles;
        final BoardPanel boardPanel = new BoardPanel();
        final JLabel turnLabel = wrapLabel(BIG_FONT);
        final JLabel evalLabel = wrapLabel(BIG_FONT);
        final JLabel positionLabel = wrapLabel(SMALL_FONT);
        final JCheckBox showArrow = new JCheckBox("Show best move arrow", true);
        /** Display only: X and O swapped (pieces, colours, text), e.g. to match a puzzle shown that way. */
        final JCheckBox swapBox = new JCheckBox("Show X and O swapped");
        final JCheckBox colorTargets = new JCheckBox("Colour target squares by result", true);
        final JCheckBox editMode = new JCheckBox("Edit mode: drag any piece to any empty square");
        /** Whose turn it is, as shown. Changing it re-analyses the same pieces with the other side to move. */
        final JComboBox<String> sideBox = new JComboBox<>(new String[]{"X to move", "O to move"});
        /** Placing pieces by hand: click empty -> X -> O -> empty. */
        final JToggleButton placeButton = new JToggleButton("Place pieces by hand");
        final Set<Integer> placeX = new LinkedHashSet<>(), placeO = new LinkedHashSet<>();
        final JLabel placeStatus = new JLabel(" ");
        final DefaultTableModel movesModel = new DefaultTableModel(new Object[]{"Move", "Result"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        final JTable movesTable = new JTable(movesModel);
        final JTextArea pvArea = new JTextArea();
        /** "Why this move": the humanlike computer's choice here, and the numbers behind it. */
        final JTextArea whyArea = new JTextArea();
        Humanlike.Choice why;
        final DefaultListModel<String> lineModel = new DefaultListModel<>();
        final JList<String> lineList = new JList<>(lineModel);
        final List<Node> lineNodes = new ArrayList<>();
        final JTextField boardField = new JTextField(8);
        final JTextField piecesField = new JTextField(22);
        List<MoveEval> evals = new ArrayList<>();
        Node root, current;
        boolean updating;

        AnalyzerScreen(View view, String screenName, String subtitle) {
            super(new BorderLayout());
            v = view;
            rules = view.r;
            this.screenName = screenName;
            boardPanel.view = view;
            setBackground(BG);
            add(header(screenName, subtitle), BorderLayout.NORTH);

            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            boardPanel.setBorder(new EmptyBorder(10, 10, 0, 10));
            center.add(boardPanel, BorderLayout.CENTER);
            JPanel nav = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 8));
            nav.setOpaque(false);
            nav.add(button("|<", this::first));
            nav.add(button("< Back", this::back));
            nav.add(button("Forward >", this::forward));
            nav.add(button(">|", this::last));
            nav.add(Box.createHorizontalStrut(12));
            nav.add(button("Play best move", this::playBest));
            nav.add(Box.createHorizontalStrut(12));
            nav.add(button("Export\u2026", this::export));
            nav.add(button("Import\u2026", () -> importFile(this)));
            center.add(nav, BorderLayout.SOUTH);
            add(center, BorderLayout.CENTER);

            JPanel side = sidePanel();
            addRow(side, turnLabel);
            addRow(side, evalLabel);
            addRow(side, positionLabel);

            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("Moves", movesTab());
            tabs.addTab("Move tree", lineTab());
            tabs.addTab("Set up position", setupTab());
            tabs.addTab("Why this move", whyTab());
            tabs.setAlignmentX(LEFT_ALIGNMENT);
            side.add(tabs);
            add(side, BorderLayout.EAST);

            boardPanel.setController(new BoardController() {
                @Override
                public boolean canPick(int square) {
                    long b = current.board;
                    if (editMode.isSelected()) return v.ownerOf(b, square) >= 0;
                    return v.gameOverText(b, false) == null && v.ownerOf(b, square) == rules.turn(b);
                }

                @Override
                public Set<Integer> targets(int square) {
                    return editMode.isSelected() ? v.emptySquares(current.board) : v.legalTargets(current.board, square);
                }

                @Override
                public void moved(int from, int to) {
                    long next = rules.apply(current.board, from, to);
                    if (editMode.isSelected()) setPlaced(displayed(next));   // the side to move stays as chosen
                    else playMove(next);
                }

                @Override
                public boolean clicked(int square) {
                    if (!placeButton.isSelected()) return false;
                    placeClick(square);
                    return true;
                }

                @Override
                public Color targetColor(int from, int to) {
                    if (editMode.isSelected() || !colorTargets.isSelected()) return null;
                    return v.evalMove(current.board, rules.apply(current.board, from, to)).color();
                }
            });
            long start = rules.start();
            if (start < 0) {
                int[] ls = rules.puzzleLengths();
                int n = ls.length > 1 ? ls[1] : ls[0];
                start = rules.puzzle(n, 0);
            }
            setRoot(start);
        }

        private JComponent movesTab() {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.setBorder(new EmptyBorder(6, 6, 6, 6));
            JPanel options = new JPanel(new GridLayout(3, 1));
            showArrow.addActionListener(e -> refresh());
            colorTargets.addActionListener(e -> boardPanel.repaint());
            options.add(showArrow);
            swapBox.setToolTipText("Display only: X pieces are drawn as O and the other way round. Turned on automatically when "
                    + "you open a puzzle that was shown swapped, or when your choice of who moves needs it.");
            swapBox.addActionListener(e -> refresh());
            options.add(swapBox);
            options.add(colorTargets);
            panel.add(options, BorderLayout.NORTH);

            movesTable.setFont(BODY_FONT);
            movesTable.setRowHeight(22);
            movesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            movesTable.getTableHeader().setReorderingAllowed(false);
            movesTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean focus, int row, int col) {
                    Component c = super.getTableCellRendererComponent(t, val, sel, focus, row, col);
                    if (!sel && row < evals.size()) c.setForeground(evals.get(row).color());
                    setFont(col == 1 ? BOLD_FONT : BODY_FONT);
                    return c;
                }
            });
            movesTable.getSelectionModel().addListSelectionListener(e -> {
                if (updating || e.getValueIsAdjusting()) return;
                int row = movesTable.getSelectedRow();
                if (row >= 0 && row < evals.size()) {
                    boardPanel.arrow = new int[]{evals.get(row).from, evals.get(row).to};
                    boardPanel.arrowColor = new Color(40, 90, 200, 170);
                    boardPanel.repaint();
                }
            });
            movesTable.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    int row = movesTable.rowAtPoint(e.getPoint());
                    if (e.getClickCount() == 2 && row >= 0 && row < evals.size() && !placeButton.isSelected()) playMove(evals.get(row).next);
                }
            });
            JScrollPane tableScroll = new JScrollPane(movesTable);
            tableScroll.setPreferredSize(new Dimension(300, 200));
            JLabel tip = new JLabel("Click a move to preview it, double-click to play it.");
            tip.setFont(SMALL_FONT);
            tip.setForeground(DRAW);
            JPanel tablePanel = new JPanel(new BorderLayout(0, 3));
            tablePanel.add(tableScroll, BorderLayout.CENTER);
            tablePanel.add(tip, BorderLayout.SOUTH);
            panel.add(tablePanel, BorderLayout.CENTER);

            pvArea.setEditable(false);
            pvArea.setFont(MONO_FONT);
            pvArea.setRows(4);
            pvArea.setMargin(new Insets(4, 6, 4, 6));
            JScrollPane pvScroll = new JScrollPane(pvArea);
            pvScroll.setPreferredSize(new Dimension(300, 95));
            panel.add(section("Best line", pvScroll), BorderLayout.SOUTH);
            return panel;
        }

        private JComponent whyTab() {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.setBorder(new EmptyBorder(6, 6, 6, 6));
            JLabel tip = new JLabel("<html><div style='width:280px'>The move the computer would play here when it plays "
                    + "like a person, and why. It only ever picks among the best moves.</div></html>");
            tip.setFont(SMALL_FONT);
            tip.setForeground(DRAW);
            panel.add(tip, BorderLayout.NORTH);
            whyArea.setEditable(false);
            whyArea.setFont(MONO_FONT);
            whyArea.setLineWrap(false);
            whyArea.setMargin(new Insets(4, 6, 4, 6));
            JScrollPane scroll = new JScrollPane(whyArea);
            scroll.setPreferredSize(new Dimension(300, 330));
            panel.add(scroll, BorderLayout.CENTER);
            JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
            buttons.add(button("Play this move", () -> {
                if (why != null && why.move != -1 && !editMode.isSelected() && !placeButton.isSelected()) playMove(why.move);
            }));
            buttons.add(button("Show the rules", this::showWhyRules));
            panel.add(buttons, BorderLayout.SOUTH);
            return panel;
        }

        void showWhyRules() {
            JTextArea t = new JTextArea(WHY_RULES);
            t.setEditable(false);
            t.setLineWrap(true);
            t.setWrapStyleWord(true);
            t.setFont(BODY_FONT);
            t.setMargin(new Insets(8, 10, 8, 10));
            JScrollPane sc = new JScrollPane(t);
            sc.setPreferredSize(new Dimension(560, 420));
            JOptionPane.showMessageDialog(this, sc, "How the computer plays like a person", JOptionPane.PLAIN_MESSAGE);
        }

        /** The "Why this move" text for the current position. */
        String whyText(long b, boolean sw) {
            if (v.gameOverText(b, false) != null) return "The game is over.";
            why = Humanlike.choose(rules, b, null);
            if (why.move == -1) return "No move to explain.";
            StringBuilder sb = new StringBuilder();
            String mover = side(rules.turn(b), sw), other = side(1 - rules.turn(b), sw);
            sb.append("Plays ").append(v.moveText(b, why.move, sw)).append("\n");
            sb.append(wrap("Why: " + why.decidedBy + ".")).append("\n");
            sb.append(why.candidates.size()).append(" of ").append(why.legalMoves).append(" moves are best");
            if (why.situation == Humanlike.LOSING) {
                sb.append(";\n").append(mover).append(" loses in ").append((rules.distance(why.move) + 1) / 2)
                        .append(" whatever it does.\n\n");
                sb.append(wrap("Score: 2 per easy-to-see winning reply for " + other + ", 1 per quiet one, minus 1 if "
                        + mover + " makes its own threat. Lowest is played.")).append("\n\n");
                sb.append(String.format("%-7s%5s%5s%6s%4s%4s%4s%n", "Move", "Scr", "Easy", "Quiet", "Thr", "Blk", "Nr"));
                for (int i = 0; i < why.candidates.size(); i++) {
                    Humanlike.Candidate c = why.candidates.get(i);
                    sb.append(String.format("%-7s%5d%5d%6d%4s%4s%4d%n", (i == 0 ? ">" : " ") + rules.sq(c.from) + "-" + rules.sq(c.to),
                            c.score, c.obviousReplies, c.quietReplies, c.counterThreat ? "y" : "-", c.block ? "y" : "-", c.near));
                }
                sb.append("\nThr = makes its own threat, Blk = blocks\nyour two in a row, Nr = steps to your\nnearest piece.\n");
            } else if (why.situation == Humanlike.WINNING) {
                int moves = (rules.distance(b) + 1) / 2;
                sb.append(";\n").append(mover).append(" wins in ").append(moves).append(moves == 1 ? " move" : " moves").append(".\n\n");
                if (why.candidates.get(0).winsAtOnce) {
                    sb.append("It makes three in a row now.\n");
                } else {
                    sb.append(wrap("Safe: " + other + "'s replies that don't lose at once (fewer = more forcing). "
                            + "Follow: winning moves left against the best defence (more = easier).")).append("\n\n");
                    sb.append(String.format("%-8s%6s%8s%n", "Move", "Safe", "Follow"));
                    for (int i = 0; i < why.candidates.size(); i++) {
                        Humanlike.Candidate c = why.candidates.get(i);
                        sb.append(String.format("%-8s%6d%8d%n", (i == 0 ? ">" : " ") + rules.sq(c.from) + "-" + rules.sq(c.to),
                                c.safeReplies, c.followUps));
                    }
                }
            } else {
                sb.append("; it's a draw.\n").append(wrap("No humanlike rule for draws yet: any drawing move.")).append("\n");
            }
            if (why.tied > 1) sb.append("\n").append(wrap(why.tied + " moves tie on everything; in a game one of them is picked at random.")).append("\n");
            return sb.toString();
        }

        /** Breaks text into lines of at most 38 characters (the sidebar's width in the monospaced font). */
        String wrap(String text) {
            StringBuilder out = new StringBuilder(), lineSb = new StringBuilder();
            for (String w : text.split(" ")) {
                if (lineSb.length() > 0 && lineSb.length() + 1 + w.length() > 38) {
                    out.append(lineSb).append("\n");
                    lineSb.setLength(0);
                }
                if (lineSb.length() > 0) lineSb.append(' ');
                lineSb.append(w);
            }
            return out.append(lineSb).toString();
        }

        private JComponent lineTab() {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.setBorder(new EmptyBorder(6, 6, 6, 6));
            lineList.setFont(MONO_FONT);
            lineList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            lineList.addListSelectionListener((ListSelectionEvent e) -> {
                if (updating || e.getValueIsAdjusting()) return;
                int i = lineList.getSelectedIndex();
                if (i >= 0 && i < lineNodes.size()) {
                    current = lineNodes.get(i);
                    refresh();
                }
            });
            panel.add(new JScrollPane(lineList), BorderLayout.CENTER);
            JLabel tip = new JLabel("<html>Click a move to jump to it. Playing a different move from an earlier position starts a "
                    + "new branch; branches are listed in the Moves tab as soon as you go back.</html>");
            tip.setFont(SMALL_FONT);
            tip.setForeground(DRAW);
            JPanel bottom = new JPanel(new BorderLayout(0, 6));
            bottom.add(tip, BorderLayout.CENTER);
            bottom.add(button("Delete moves after this position", this::deleteAfter), BorderLayout.SOUTH);
            panel.add(bottom, BorderLayout.SOUTH);
            return panel;
        }

        private JComponent setupTab() {
            JPanel panel = new JPanel();
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setBorder(new EmptyBorder(8, 8, 8, 8));

            // Placing pieces by hand, and whose turn it is
            JPanel placeRow = new JPanel(new BorderLayout(6, 0));
            placeRow.add(placeButton, BorderLayout.CENTER);
            placeRow.add(button("Clear board", this::clearPlacement), BorderLayout.EAST);
            placeButton.setFocusPainted(false);
            placeButton.addActionListener(e -> setPlacing(placeButton.isSelected()));
            addRow(panel, placeRow);
            placeStatus.setFont(SMALL_FONT);
            placeStatus.setForeground(DRAW);
            addRow(panel, placeStatus);
            JPanel sideRow = new JPanel(new BorderLayout(6, 0));
            sideRow.add(new JLabel("Whose turn:"), BorderLayout.WEST);
            sideRow.add(sideBox, BorderLayout.CENTER);
            sideBox.addActionListener(e -> {
                if (updating) return;
                if (placeButton.isSelected()) placementChanged();
                else setPlaced(displayed(current.board));
            });
            addRow(panel, sideRow);

            JLabel piecesLabel = new JLabel("Or type the pieces (" + rules.p + " X squares, then " + rules.p + " O squares):");
            addRow(panel, piecesLabel);
            JPanel piecesRow = new JPanel(new BorderLayout(6, 0));
            piecesRow.add(piecesField, BorderLayout.CENTER);
            piecesRow.add(button("Set", this::setPieces), BorderLayout.EAST);
            piecesField.addActionListener(e -> setPieces());
            addRow(panel, piecesRow);
            JLabel example = new JLabel(rules.n == 4
                    ? "<html>e.g. <tt>X: B4 D4 A1 C1  O: A4 C4 B1 D1</tt> or <tt>2,4,13,15,1,3,14,16</tt></html>"
                    : "<html>e.g. <tt>X: A5 B4 C3 D2 E1 A1  O: E5 D4 B2 A2 B1 C1</tt></html>");
            example.setFont(SMALL_FONT);
            example.setForeground(DRAW);
            addRow(panel, example);

            JPanel boardRow = new JPanel(new BorderLayout(6, 0));
            boardRow.add(new JLabel((rules.n == 4 ? "Board" : "Position") + " number (0-" + rules.maxNumber() + "):"), BorderLayout.WEST);
            boardRow.add(boardField, BorderLayout.CENTER);
            boardRow.add(button("Go", this::gotoBoardNumber), BorderLayout.EAST);
            boardField.addActionListener(e -> gotoBoardNumber());
            addRow(panel, boardRow);

            editMode.addActionListener(e -> {
                if (editMode.isSelected() && placeButton.isSelected()) {
                    placeButton.setSelected(false);
                    setPlacing(false);
                }
                boardPanel.clearSelection();
                refresh();
            });
            addRow(panel, editMode);

            JLabel note = new JLabel("<html>In a game, whose turn it is follows from where the pieces stand (every move changes the "
                    + "colour parity). When you set up a position yourself you choose who moves; if that doesn't match the "
                    + "parity, X and O are swapped behind the scenes and still shown as you placed them. Nothing extra is "
                    + "stored for this.</html>");
            note.setFont(SMALL_FONT);
            note.setForeground(DRAW);
            addRow(panel, note);

            JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
            if (rules.start() >= 0) {
                buttons.add(button("Starting position", () -> {
                    swapBox.setSelected(false);
                    setRoot(rules.start());
                }));
            }
            buttons.add(button("Practice as puzzle", this::practiceAsPuzzle));
            addRow(panel, buttons);
            panel.add(Box.createVerticalGlue());
            return panel;
        }

        // ----- setting up positions -----
        /** The position as shown on screen (the stored one, with X and O swapped back if the display swaps them). */
        long displayed(long stored) {
            return swapBox.isSelected() ? rules.swapColors(stored) : stored;
        }

        /**
         * Analyses a position set up by hand, with the side to move chosen in "Whose turn". If the pieces' parity
         * gives the other side the move, the stored position has X and O swapped and the display swaps them back.
         */
        void setPlaced(long shown) {
            int want = sideBox.getSelectedIndex();
            boolean sw = rules.turn(shown) != want;
            swapBox.setSelected(sw);
            setRoot(sw ? rules.swapColors(shown) : shown);
        }

        void setPlacing(boolean on) {
            if (on) {
                editMode.setSelected(false);
                placeX.clear();
                placeO.clear();
                int[] p = rules.pieces(displayed(current.board));
                for (int i = 0; i < 2 * rules.p; i++) (i < rules.p ? placeX : placeO).add(p[i]);
                boardPanel.placeX = placeX;
                boardPanel.placeO = placeO;
                placementChanged();
            } else {
                boardPanel.placeX = boardPanel.placeO = null;
                placeStatus.setText(" ");
                refresh();
            }
        }

        void clearPlacement() {
            if (!placeButton.isSelected()) {
                placeButton.setSelected(true);
                setPlacing(true);
            }
            placeX.clear();
            placeO.clear();
            placementChanged();
        }

        /** Click while placing: an empty square gets an X (or an O if X has all its pieces), an X becomes an O, an O goes. */
        void placeClick(int square) {
            if (placeX.remove(square)) {
                if (placeO.size() < rules.p) placeO.add(square);
            } else if (placeO.remove(square)) {
                // now empty
            } else if (placeX.size() < rules.p) {
                placeX.add(square);
            } else if (placeO.size() < rules.p) {
                placeO.add(square);
            } else {
                placeStatus.setText("Both sides have all " + rules.p + " pieces: click a piece to change or remove it.");
                return;
            }
            placementChanged();
        }

        void placementChanged() {
            boolean complete = placeX.size() == rules.p && placeO.size() == rules.p;
            if (complete) {
                int[] sqs = new int[2 * rules.p];
                int k = 0;
                for (int q : placeX) sqs[k++] = q;
                for (int q : placeO) sqs[k++] = q;
                placeStatus.setText("All pieces placed: analysing. Keep clicking to change them, or press the button again to finish.");
                setPlaced(rules.fromPieces(sqs));
            } else {
                placeStatus.setText("Click squares: empty \u2192 X \u2192 O \u2192 empty.  X: " + placeX.size() + "/" + rules.p
                        + "   O: " + placeO.size() + "/" + rules.p);
                updating = true;
                boardPanel.arrow = null;
                boardPanel.lastMove = null;
                boardPanel.winLine = Collections.emptySet();
                setWrapped(turnLabel, "Placing pieces", ACCENT);
                setWrapped(evalLabel, "Place " + rules.p + " X and " + rules.p + " O to see the analysis.", DRAW);
                positionLabel.setText(" ");
                movesModel.setRowCount(0);
                evals = new ArrayList<>();
                pvArea.setText("");
                updating = false;
                boardPanel.repaint();
            }
        }

        // ----- tree operations -----
        void setRoot(long board) {
            root = new Node(board, null);
            current = root;
            refresh();
        }

        /** Opens a position; swap shows it with X and O swapped, as the screen it came from did. */
        void loadPosition(long board, boolean swap) {
            leaveSetupModes();
            swapBox.setSelected(swap);
            setRoot(board);
        }

        void loadLine(List<Long> line, boolean swap) {
            leaveSetupModes();
            swapBox.setSelected(swap);
            root = new Node(line.get(0), null);
            Node n = root;
            for (int i = 1; i < line.size(); i++) {
                Node child = new Node(line.get(i), n);
                n.children.add(child);
                n.lastChild = child;
                n = child;
            }
            current = n;
            refresh();
        }

        void leaveSetupModes() {
            editMode.setSelected(false);
            if (placeButton.isSelected()) {
                placeButton.setSelected(false);
                boardPanel.placeX = boardPanel.placeO = null;
                placeStatus.setText(" ");
            }
        }

        void playMove(long next) {
            if (placeButton.isSelected()) return;
            Node target = null;
            for (Node child : current.children) if (child.board == next) target = child;
            if (target == null) {
                target = new Node(next, current);
                current.children.add(target);
            }
            current.lastChild = target;
            current = target;
            refresh();
        }

        void back() {
            if (current.parent != null && !placeButton.isSelected()) {
                current = current.parent;
                refresh();
            }
        }

        void forward() {
            if (placeButton.isSelected()) return;
            Node next = current.lastChild != null ? current.lastChild : (current.children.isEmpty() ? null : current.children.get(0));
            if (next != null) {
                current.lastChild = next;
                current = next;
                refresh();
            }
        }

        void first() {
            if (placeButton.isSelected()) return;
            current = root;
            refresh();
        }

        void last() {
            if (placeButton.isSelected()) return;
            while (current.lastChild != null || !current.children.isEmpty()) {
                Node next = current.lastChild != null ? current.lastChild : current.children.get(0);
                current.lastChild = next;
                current = next;
            }
            refresh();
        }

        void playBest() {
            if (editMode.isSelected() || placeButton.isSelected()) return;
            long best = v.bestMove(current.board, false);
            if (best != -1) playMove(best);
        }

        void deleteAfter() {
            current.children.clear();
            current.lastChild = null;
            refresh();
        }

        void gotoBoardNumber() {
            try {
                long b = rules.fromNumber(Long.parseLong(boardField.getText().trim()));
                leaveSetupModes();
                swapBox.setSelected(false);
                setRoot(b);
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter a number from 0 to " + rules.maxNumber() + ".", "Number",
                        JOptionPane.WARNING_MESSAGE);
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Number", JOptionPane.WARNING_MESSAGE);
            }
        }

        void setPieces() {
            try {
                long shown = rules.fromPieces(rules.parsePieces(piecesField.getText()));
                leaveSetupModes();
                setPlaced(shown);
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Pieces", JOptionPane.WARNING_MESSAGE);
            }
        }

        void practiceAsPuzzle() {
            long b = current.board;
            int turn = rules.turn(b);
            if (v.gameOverText(b, false) != null || rules.result(b) != turn + 1) {
                JOptionPane.showMessageDialog(this, "A puzzle needs a position where the side to move can force a win.\n"
                        + "This position: " + v.resultText(b, swapBox.isSelected()) + ".", "Practice as puzzle", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int len = (rules.distance(b) + 1) / 2, shortest = rules.puzzleLengths()[0];
            if (len < shortest) {                         // 5x5 has no 1-move puzzles
                JOptionPane.showMessageDialog(this, "This is a win in " + len + (len == 1 ? " move" : " moves") + ". Puzzles on this board "
                        + "start at " + shortest + " moves.", "Practice as puzzle", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            puzzles.load(b, true);
            showScreen(puzzles.screenName);
        }

        // ----- export / import -----
        /** Exports the starting position, or that plus every move and branch explored (and which position is shown). */
        void export() {
            int how = askHowMuch(this, "analysis", "Whole move tree");
            if (how < 0) return;
            saveText(this, "analysis-" + rules.name + "-" + rules.number(root.board) + ".txt", exportText(how == 1));
        }

        String exportText(boolean whole) {
            int how = whole ? 1 : 0;
            boolean sw = swapBox.isSelected();
            StringBuilder sb = new StringBuilder(Exports.header("analyzer", rules.n));
            sb.append(Exports.position(rules, displayed(root.board), rules.turn(root.board) ^ (sw ? 1 : 0)));
            sb.append("Saved: ").append(how == 0 ? "start only" : "whole move tree").append('\n');
            if (how == 1 && !root.children.isEmpty()) {
                sb.append("Moves (\"(\" starts a different move from the same position, \"*\" marks the position on screen):\n");
                writeVariation(sb, main(root), 0, false, sw);
            }
            return sb.toString();
        }

        private Node main(Node n) {
            return n.lastChild != null ? n.lastChild : n.children.isEmpty() ? null : n.children.get(0);
        }

        /** Writes a line of play from `first`; alternatives to each main move follow it, one level deeper. */
        private void writeVariation(StringBuilder sb, Node first, int level, boolean branch, boolean sw) {
            Node n = first;
            boolean firstLine = true;
            while (n != null) {
                sb.append(Exports.moveLine(rules, level, branch && firstLine, n.depth(), rules.turn(n.parent.board) ^ (sw ? 1 : 0),
                        n.from, n.to, n == current));
                if (!(branch && firstLine)) {
                    for (Node sib : n.parent.children) if (sib != n) writeVariation(sb, sib, level + 1, true, sw);
                }
                firstLine = false;
                n = main(n);
            }
        }

        /** Loads an exported analysis (or a game or duel minigame): the position, every move and branch, and the position on screen. */
        void importDoc(Exports.Doc d) {
            long start = storedOf(rules, d.pieces, d.toMove);
            boolean sw = rules.turn(rules.fromPieces(d.pieces)) != d.toMove;
            // build the tree first, so a bad file changes nothing
            Node newRoot = new Node(start, null);
            List<Node> nodes = new ArrayList<>();
            for (Exports.Move m : d.moves) {
                Node parent = m.parent < 0 ? newRoot : nodes.get(m.parent);
                Node child = new Node(legalMove(rules, parent.board, m.from, m.to), parent);
                parent.children.add(child);
                if (parent.lastChild == null) parent.lastChild = child;
                nodes.add(child);
            }
            leaveSetupModes();
            swapBox.setSelected(sw);
            root = newRoot;
            int cur = d.startOnly ? -1 : d.currentMove();
            current = cur < 0 ? root : nodes.get(cur);
            for (Node n = current; n.parent != null; n = n.parent) n.parent.lastChild = n;   // Forward follows the shown line
            refresh();
        }

        // ----- display -----
        void refresh() {
            updating = true;
            long b = current.board;
            boolean sw = swapBox.isSelected();
            boardPanel.swapSymbols = sw;
            boardPanel.setBoard(b);
            boardPanel.lastMove = current.from == -1 ? null : new int[]{current.from, current.to};
            boardPanel.winLine = v.winningSquares(b);
            boardPanel.arrowColor = new Color(28, 135, 68, 170);
            evals = v.evaluateMoves(b);
            boardPanel.arrow = (showArrow.isSelected() && !editMode.isSelected() && !evals.isEmpty())
                    ? new int[]{evals.get(0).from, evals.get(0).to} : null;

            String over = v.gameOverText(b, sw);
            int turn = rules.turn(b);
            sideBox.setSelectedIndex(sw ? 1 - turn : turn);
            if (placeButton.isSelected()) {
                setWrapped(turnLabel, "Placing pieces (" + side(turn, sw) + " to move)", ACCENT);
            } else if (editMode.isSelected()) {
                setWrapped(turnLabel, "Editing position (" + side(turn, sw) + " to move)", ACCENT);
            } else if (over != null) {
                setWrapped(turnLabel, v.impossible(b) ? "Impossible position" : "Game over", v.impossible(b) ? LOSS : ACCENT);
            } else {
                setWrapped(turnLabel, side(turn, sw) + " to move", sideColor(turn, sw));
            }
            setWrapped(evalLabel, v.resultText(b, sw), v.impossible(b) ? LOSS : over != null ? ACCENT : v.resultColor(b, sw));
            setWrapped(positionLabel, v.numberText(b) + "    " + v.piecesText(b)
                    + (sw ? "\n(stored with X and O swapped: these are the stored sides)" : ""), DRAW);

            movesModel.setRowCount(0);
            for (MoveEval e : evals) movesModel.addRow(new Object[]{v.moveText(b, e.next, sw), e.resultLabel()});

            if (over != null) {
                pvArea.setText(v.impossible(b) ? "This position can't come up in a game." : "The game is over.");
            } else if (rules.result(b) == 0) {
                pvArea.setText(v.lineText(b, v.principalVariation(b, 8), sw) + "  \u2026\n(drawn: neither side can force a win)");
            } else {
                pvArea.setText(v.lineText(b, v.principalVariation(b, 64), sw));
            }
            pvArea.setCaretPosition(0);
            whyArea.setText(placeButton.isSelected() || editMode.isSelected() ? "Finish setting up the position first."
                    : v.impossible(b) ? "This position can't come up in a game." : whyText(b, sw));
            whyArea.setCaretPosition(0);

            // Current line: start -> current position -> remembered continuation
            lineNodes.clear();
            lineModel.clear();
            List<Node> path = new ArrayList<>();
            for (Node n = current; n != null; n = n.parent) path.add(0, n);
            Node n = current;
            while (n.lastChild != null) {
                n = n.lastChild;
                path.add(n);
            }
            int selectedIndex = 0;
            for (Node node : path) {
                if (node == current) selectedIndex = lineNodes.size();
                lineNodes.add(node);
                String text;
                if (node.parent == null) {
                    text = "Start  (" + v.numberText(node.board).toLowerCase() + ")";
                } else {
                    int d = node.depth();
                    String branches = node.parent.children.size() > 1 ? "  [" + node.parent.children.size() + " branches]" : "";
                    text = String.format("%3d. %s", d, v.moveText(node.parent.board, node.board, sw)) + branches;
                }
                lineModel.addElement(text);
            }
            lineList.setSelectedIndex(selectedIndex);
            lineList.ensureIndexIsVisible(selectedIndex);
            boardField.setText(String.valueOf(rules.number(b)));
            piecesField.setText(v.piecesText(displayed(b)));
            updating = false;
        }
    }

    static final String WHY_RULES = "The computer never gives away a result: it only looks at the moves that are best "
            + "with perfect play (the fastest win, else a draw, else the slowest loss). It picks among those like a person "
            + "would:\n\n"
            + "WHEN IT'S LOSING (every move loses as slowly as possible):\n"
            + "1. Make the win hardest to find. For each move, it counts your replies that keep your fastest win. A reply "
            + "that makes a threat (two in a row with a piece ready to fill the gap) is easy to see and counts 2 points; "
            + "a quiet one (you win because it runs out of good moves, with nothing visible) counts 1.\n"
            + "2. Hit back: if the move makes its own threat (three in a row next move unless you stop it), 1 point off. "
            + "You have to notice it before you go for your win.\n"
            + "The lowest score is played. If that's a tie: a move into the gap of your two in a row, then a move that "
            + "stays nearest your pieces, then any of the tied moves at random.\n\n"
            + "WHEN IT'S WINNING (all its fastest wins):\n"
            + "1. Most forcing: it counts your replies after which it can't make three in a row at once (\"safe\" "
            + "replies). Fewer is more forcing; 0 means every reply loses straight away.\n"
            + "2. If that's a tie: the move that keeps the most ways to finish against your best defence (the easiest win "
            + "to carry out), then any of the tied moves at random.\n\n"
            + "WHEN IT'S A DRAW: any drawing move, at random.";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(GameGUI::new);
    }
}
