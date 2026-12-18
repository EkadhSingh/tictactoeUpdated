import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.ListSelectionEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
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

    // All 24 lines of three on a 4x4 board (squares 1-16)
    static final int[][] LINES = buildLines();

    private Boards boards;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Random random = new Random();
    PlayScreen playScreen;
    PuzzleScreen puzzleScreen;
    AnalyzerScreen analyzerScreen;
    Play3DScreen play3DScreen;
    Play3DScreen play3x3Screen;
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
                return new Boards();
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
        add(cardPanel);
        setSize(1100, 740);
        buildScreens();
    }

    private void buildScreens() {
        playScreen = new PlayScreen();
        puzzleScreen = new PuzzleScreen();
        analyzerScreen = new AnalyzerScreen();
        cardPanel.add(createHomeScreen(), "Home");
        cardPanel.add(playScreen, "Play");
        cardPanel.add(puzzleScreen, "Puzzles");
        cardPanel.add(analyzerScreen, "Analyzer");
        play3DScreen = new Play3DScreen(Game3D.CUBE4, header("4x4x4",
                "Three of one colour in a line wins. Red + Blue against Green + Yellow."));
        cardPanel.add(play3DScreen, "4x4x4");
        play3x3Screen = new Play3DScreen(Game3D.CUBE3, header("3x3x3",
                "X against O. Three in a line wins. The brick in the centre blocks every line through it."));
        cardPanel.add(play3x3Screen, "3x3x3");
        play7x7Screen = new Play3DScreen(Game3D.GRID7, header("7x7",
                "X against O on a 7x7 board. Four in a row wins."));
        cardPanel.add(play7x7Screen, "7x7");
        duelScreen = new DuelScreen(this, boards, header("Duel",
                "Two players, two devices: take turns attacking and defending puzzles against the clock."));
        cardPanel.add(duelScreen, "Duel");
        showScreen("Home");
    }

    void showScreen(String name) {
        if (name.equals("Puzzles") && puzzleScreen.startBoard == -1) {
            puzzleScreen.newPuzzle();
        }
        if (name.equals("Duel")) duelScreen.opened();
        cards.show(cardPanel, name);
    }

    // =====================================================================
    // Game helpers built on the solved table
    // =====================================================================

    static int[][] buildLines() {
        List<int[]> lines = new ArrayList<>();
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                for (int[] d : dirs) {
                    int r2 = r + 2 * d[0], c2 = c + 2 * d[1];
                    if (r2 >= 0 && r2 < 4 && c2 >= 0 && c2 < 4) {
                        lines.add(new int[]{r * 4 + c + 1, (r + d[0]) * 4 + c + d[1] + 1, r2 * 4 + c2 + 1});
                    }
                }
            }
        }
        return lines.toArray(new int[0][]);
    }

    /** Square number (1-16, top left = 1) to its label, e.g. 1 -> "A4", 16 -> "D1". */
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

    /** "A4" or "a4" -> 1; "1".."16" -> itself; otherwise -1. */
    static int parseSquare(String token) {
        token = token.trim().toUpperCase();
        if (token.matches("[A-D][1-4]")) {
            int col = token.charAt(0) - 'A';
            int row = 4 - (token.charAt(1) - '0');
            return row * 4 + col + 1;
        }
        if (token.matches("\\d{1,2}")) {
            int n = Integer.parseInt(token);
            if (n >= 1 && n <= 16) return n;
        }
        return -1;
    }

    /** Parses 8 squares (4 X then 4 O), as numbers or coordinates. "X" and "O" labels are ignored. */
    static int[] parsePieces(String text) {
        List<Integer> squares = new ArrayList<>();
        for (String token : text.toUpperCase().split("[^A-Z0-9]+")) {
            if (token.isEmpty() || token.equals("X") || token.equals("O")) continue;
            int s = parseSquare(token);
            if (s == -1) throw new IllegalArgumentException("\"" + token + "\" is not a square. Use A1-D4 or 1-16.");
            squares.add(s);
        }
        if (squares.size() != 8) {
            throw new IllegalArgumentException("Enter exactly 8 squares (4 for X, then 4 for O); found " + squares.size() + ".");
        }
        if (new HashSet<>(squares).size() != 8) {
            throw new IllegalArgumentException("Two pieces can't share a square.");
        }
        int[] out = new int[8];
        for (int i = 0; i < 8; i++) out[i] = squares.get(i);
        return out;
    }

    String piecesText(int board) {
        int[] p = boards.getPieces(board);
        StringBuilder sb = new StringBuilder("X:");
        for (int i = 0; i < 4; i++) sb.append(' ').append(sq(p[i]));
        sb.append("   O:");
        for (int i = 4; i < 8; i++) sb.append(' ').append(sq(p[i]));
        return sb.toString();
    }

    /** 0 if an X is on the square, 1 if an O is, -1 if empty. */
    int ownerOf(int board, int square) {
        int[] p = boards.getPieces(board);
        for (int i = 0; i < 8; i++) {
            if (p[i] == square) return i < 4 ? 0 : 1;
        }
        return -1;
    }

    Set<Integer> legalTargets(int board, int square) {
        Set<Integer> result = new LinkedHashSet<>();
        boolean[] occupied = new boolean[17];
        for (int s : boards.getPieces(board)) occupied[s] = true;
        int r = (square - 1) / 4, c = (square - 1) % 4;
        int[][] neighbours = {{r - 1, c}, {r + 1, c}, {r, c - 1}, {r, c + 1}};
        for (int[] n : neighbours) {
            if (n[0] < 0 || n[0] > 3 || n[1] < 0 || n[1] > 3) continue;
            int t = n[0] * 4 + n[1] + 1;
            if (!occupied[t]) result.add(t);
        }
        return result;
    }

    Set<Integer> emptySquares(int board) {
        Set<Integer> result = new LinkedHashSet<>();
        boolean[] occupied = new boolean[17];
        for (int s : boards.getPieces(board)) occupied[s] = true;
        for (int s = 1; s <= 16; s++) if (!occupied[s]) result.add(s);
        return result;
    }

    /** Squares that are part of a completed line of three. */
    Set<Integer> winningSquares(int board) {
        Set<Integer> result = new HashSet<>();
        int[] p = boards.getPieces(board);
        for (int sideIndex = 0; sideIndex < 2; sideIndex++) {
            boolean[] mine = new boolean[17];
            for (int i = sideIndex * 4; i < sideIndex * 4 + 4; i++) mine[p[i]] = true;
            for (int[] line : LINES) {
                if (mine[line[0]] && mine[line[1]] && mine[line[2]]) {
                    for (int s : line) result.add(s);
                }
            }
        }
        return result;
    }

    /** Why the game is over at this position, or null if it isn't. */
    String gameOverText(int board) {
        return gameOverText(board, false);
    }

    String gameOverText(int board, boolean swap) {
        int status = boards.threeInRowStatus(board);
        if (status == 3) return "Both sides have three in a row (impossible position)";
        if (status == 1 || status == 2) {
            String w = side(status - 1, swap);
            return w + " has three in a row \u2014 " + w + " wins!";
        }
        if (boards.findPossibleMoves(board).length == 0) {
            int turn = boards.getTurn(board);
            return side(turn, swap) + " has no legal moves \u2014 " + side(1 - turn, swap) + " wins!";
        }
        return null;
    }

    /** The result with perfect play, e.g. "X wins in 3 moves". Moves are counted for the winner. */
    String resultText(int board) {
        return resultText(board, false);
    }

    String resultText(int board, boolean swap) {
        String over = gameOverText(board, swap);
        if (over != null) return over;
        int result = boards.getResult(board);
        if (result == 0) return "Draw with best play";
        int moves = (boards.getDistance(board) + 1) / 2;
        return side(result - 1, swap) + " wins in " + moves + (moves == 1 ? " move" : " moves");
    }

    Color resultColor(int board) {
        return resultColor(board, false);
    }

    Color resultColor(int board, boolean swap) {
        int result = boards.getResult(board);
        if (result == 1 || result == 2) return sideColor(result - 1, swap);
        return DRAW;
    }

    String moveText(int board, int next) {
        return moveText(board, next, false);
    }

    String moveText(int board, int next, boolean swap) {
        int[] m = boards.moveBetween(board, next);
        return side(boards.getTurn(board), swap) + " " + sq(m[0]) + "-" + sq(m[1]);
    }

    /** One legal move, scored for the side making it. */
    static class MoveEval {
        int next, from, to;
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

    MoveEval evalMove(int board, int next) {
        MoveEval m = new MoveEval();
        m.next = next;
        int[] mv = boards.moveBetween(board, next);
        m.from = mv[0];
        m.to = mv[1];
        int mover = boards.getTurn(board);
        int result = boards.getResult(next);
        m.plies = boards.getDistance(next) + 1;
        m.endsGame = gameOverText(next) != null;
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
    List<MoveEval> evaluateMoves(int board) {
        List<MoveEval> list = new ArrayList<>();
        if (gameOverText(board) != null) return list;
        for (int next : boards.findPossibleMoves(board)) list.add(evalMove(board, next));
        list.sort((a, b) -> b.score() != a.score() ? b.score() - a.score() : a.from != b.from ? a.from - b.from : a.to - b.to);
        return list;
    }

    /** Best move with perfect play: fastest win, else a draw, else the slowest loss. Returns -1 if none. */
    int bestMove(int board, boolean randomTieBreak) {
        List<MoveEval> evals = evaluateMoves(board);
        if (evals.isEmpty()) return -1;
        int best = evals.get(0).score();
        List<Integer> ties = new ArrayList<>();
        for (MoveEval e : evals) if (e.score() == best) ties.add(e.next);
        return randomTieBreak ? ties.get(random.nextInt(ties.size())) : ties.get(0);
    }

    /** The best line from this position (capped for drawn positions, which never end). */
    List<Integer> principalVariation(int board, int maxPlies) {
        List<Integer> line = new ArrayList<>();
        int b = board;
        while (line.size() < maxPlies && gameOverText(b) == null) {
            b = bestMove(b, false);
            line.add(b);
        }
        return line;
    }

    String lineText(int start, List<Integer> line) {
        return lineText(start, line, false);
    }

    String lineText(int start, List<Integer> line, boolean swap) {
        StringBuilder sb = new StringBuilder();
        int prev = start;
        for (int i = 0; i < line.size(); i++) {
            if (i > 0) sb.append(i % 2 == 0 ? "\n" : "    ");
            sb.append(moveText(prev, line.get(i), swap));
            prev = line.get(i);
        }
        return sb.toString();
    }

    /** Moves that keep the fastest win (puzzle solutions). */
    List<MoveEval> optimalWinningMoves(int board) {
        List<MoveEval> result = new ArrayList<>();
        int mover = boards.getTurn(board);
        if (boards.getResult(board) != mover + 1 || gameOverText(board) != null) return result;
        int need = boards.getDistance(board) - 1;
        for (MoveEval e : evaluateMoves(board)) {
            if (e.kind == 1 && boards.getDistance(e.next) == need) result.add(e);
        }
        return result;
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
                + "A side with no legal move loses.</div></html>");
        rules.setFont(BODY_FONT);
        rules.setAlignmentX(CENTER_ALIGNMENT);
        rules.setHorizontalAlignment(SwingConstants.CENTER);
        top.add(title);
        top.add(Box.createVerticalStrut(12));
        top.add(rules);
        panel.add(top, BorderLayout.NORTH);

        // Top row: the 4x4 board. Bottom row: the other games (3D cubes and the 7x7 board).
        JPanel boardRow = new JPanel(new GridLayout(1, 4, 20, 0));
        boardRow.setOpaque(false);
        boardRow.setPreferredSize(new Dimension(1000, 170));
        boardRow.add(menuCard("Play", "Play a game from the starting position, against a friend or the computer.",
                new Color(38, 78, 140), () -> showScreen("Play")));
        boardRow.add(menuCard("Puzzles", "Solve \"win in N moves\" puzzles generated from the solved game, or export them.",
                new Color(46, 110, 92), () -> showScreen("Puzzles")));
        boardRow.add(menuCard("Analyzer", "Set up any position and see the result of every move with perfect play.",
                new Color(120, 70, 40), () -> showScreen("Analyzer")));
        boardRow.add(menuCard("Duel", "Two players on two devices take turns attacking and defending timed puzzles.",
                new Color(170, 90, 30), () -> showScreen("Duel")));
        JPanel cubeRow = new JPanel(new GridLayout(1, 3, 20, 0));
        cubeRow.setOpaque(false);
        cubeRow.setPreferredSize(new Dimension(900, 170));
        cubeRow.add(menuCard("4x4x4", "3D: four colours, two each, in a rotatable cube. With a look-ahead solver.",
                new Color(92, 62, 140), () -> showScreen("4x4x4")));
        cubeRow.add(menuCard("3x3x3", "3D: X against O around a brick in the centre. With a look-ahead solver.",
                new Color(140, 62, 98), () -> showScreen("3x3x3")));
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
        for (String name : new String[]{"Home", "Play", "Puzzles", "Analyzer", "Duel", "4x4x4", "3x3x3", "7x7"}) {
            JButton b = new JButton(name);
            b.setFocusPainted(false);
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

        /** Optional colour for a target square (e.g. by evaluation). */
        default Color targetColor(int from, int to) {
            return null;
        }
    }

    class BoardPanel extends JPanel {
        private int board = -1;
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

        void setBoard(int board) {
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

        private int cell() {
            int size = Math.min(getWidth() - labelMargin() - 24, getHeight() - labelMargin() - 24);
            return Math.max(30, size / 4);
        }

        private int originX() {
            return labelMargin() + (getWidth() - labelMargin() - 4 * cell()) / 2;
        }

        private int originY() {
            return (getHeight() - labelMargin() - 4 * cell()) / 2;
        }

        int squareAt(Point p) {
            int c = cell();
            int x = p.x - originX(), y = p.y - originY();
            if (x < 0 || y < 0 || x >= 4 * c || y >= 4 * c) return -1;
            return (y / c) * 4 + (x / c) + 1;
        }

        Rectangle squareRect(int square) {
            int c = cell();
            return new Rectangle(originX() + ((square - 1) % 4) * c, originY() + ((square - 1) / 4) * c, c, c);
        }

        // ----- mouse -----
        private void press(MouseEvent e) {
            if (controller == null || board < 0 || !SwingUtilities.isLeftMouseButton(e)) return;
            int s = squareAt(e.getPoint());
            badMove = null;
            if (selected != -1 && targets.contains(s)) {
                int from = selected;
                clearSelection();
                controller.moved(from, s);
                return;
            }
            if (s != -1 && ownerOf(board, s) >= 0 && controller.canPick(s)) {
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
            boolean active = controller != null && board >= 0 && s != -1
                    && ((ownerOf(board, s) >= 0 && controller.canPick(s)) || targets.contains(s));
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
            g.fillRoundRect(ox - 7 + 4, oy - 7 + 4, 4 * c + 14, 4 * c + 14, 16, 16);
            g.setColor(FRAME);
            g.fillRoundRect(ox - 7, oy - 7, 4 * c + 14, 4 * c + 14, 16, 16);

            for (int s = 1; s <= 16; s++) {
                Rectangle r = squareRect(s);
                int row = (s - 1) / 4, col = (s - 1) % 4;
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
            for (int i = 0; i < 4; i++) {
                String rank = String.valueOf(4 - i);
                g.drawString(rank, ox - 14 - fm.stringWidth(rank), oy + i * c + c / 2 + fm.getAscent() / 2 - 2);
                String file = String.valueOf((char) ('A' + i));
                g.drawString(file, ox + i * c + c / 2 - fm.stringWidth(file) / 2, oy + 4 * c + 12 + fm.getAscent());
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

            int[] pieces = boards.getPieces(board);
            for (int i = 0; i < 8; i++) {
                Rectangle r = squareRect(pieces[i]);
                boolean lifted = dragging && pieces[i] == selected;
                drawPiece(g, (i < 4 ? 0 : 1) ^ (swapSymbols ? 1 : 0), r.getCenterX(), r.getCenterY(), c, lifted ? 0.25f : 1f);
            }

            if (arrow != null) drawArrow(g, arrow[0], arrow[1], arrowColor, c);

            if (dragging && dragPoint != null && selected != -1) {
                drawPiece(g, ownerOf(board, selected) ^ (swapSymbols ? 1 : 0), dragPoint.x, dragPoint.y, c * 1.1, 0.95f);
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
            JPanel buttons = new JPanel(new GridLayout(2, 2, 6, 6));
            buttons.setOpaque(false);
            buttons.add(button("New game", this::newGame));
            buttons.add(button("Analyze this game", this::analyze));
            buttons.add(undoButton);
            buttons.add(redoButton);
            addRow(side, buttons);
            showEval.setOpaque(false);
            showEval.setFont(BODY_FONT);
            showEval.addActionListener(e -> refresh());
            addRow(side, showEval);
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
                if (!isOver() && computerToMove()) playMove(bestMove(current(), true));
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
            analyzerScreen.loadLine(new ArrayList<>(history.subList(0, index + 1)));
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
        final BoardPanel boardPanel = new BoardPanel();
        final JComboBox<String> lengthBox = new JComboBox<>();
        final JLabel titleLabel = wrapLabel(BIG_FONT);
        final JLabel infoLabel = wrapLabel(SMALL_FONT);
        final JLabel feedbackLabel = wrapLabel(BODY_FONT);
        final JLabel statsLabel = wrapLabel(SMALL_FONT);
        final JTextArea solutionArea = new JTextArea();
        final List<Integer> lengths = new ArrayList<>();
        final Map<String, int[]> cache = new HashMap<>();
        int[] list = new int[0];
        int startBoard = -1;
        int current = -1;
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
        final List<Integer> line = new ArrayList<>();
        /** Puzzles shown, oldest first (at most HISTORY_MAX), and which one is on the board. */
        static final int HISTORY_MAX = 1024;
        final List<int[]> history = new ArrayList<>();   // {board, custom ? 1 : 0, hidden ? 1 : 0}
        int historyPos = -1;
        final JButton previousButton = button("Previous puzzle", this::previousPuzzle);
        final JButton nextButton = button("Next puzzle", this::nextPuzzle);
        /** Display only: show the side you solve for as its own symbol, always X, or always O. */
        final JComboBox<String> lookBox = new JComboBox<>(new String[]{"Default symbol", "Always X", "Always O"});
        /** The current puzzle is shown with X and O swapped (pieces, colours and text). */
        boolean swap;

        PuzzleScreen() {
            super(new BorderLayout());
            setBackground(BG);
            add(header("Puzzles", "Find the fastest forced win. The computer defends as long as it can."), BorderLayout.NORTH);

            int[] counts = new int[64];
            for (int i = 0; i < 900900; i++) {
                int d = boards.getDistance(i);
                int r = boards.getResult(i);
                if (d % 2 == 1 && (r == 1 || r == 2) && boards.getTurn(i) == r - 1) counts[(d + 1) / 2]++;
            }
            for (int n = 1; n < counts.length; n++) {
                if (counts[n] > 0) {
                    lengths.add(n);
                    lengthBox.addItem("Win in " + n + (n == 1 ? " move" : " moves") + "  (" + String.format("%,d", counts[n]) + ")");
                }
            }
            lengthBox.setSelectedIndex(Math.min(2, lengthBox.getItemCount() - 1));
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
            prevNext.add(previousButton);
            prevNext.add(nextButton);
            buttons.add(button("New puzzle", this::newPuzzle));
            buttons.add(prevNext);
            buttons.add(button("Restart", this::restart));
            buttons.add(button("Hint", this::hint));
            buttons.add(button("Show solution", this::showSolution));
            buttons.add(button("Open in Analyzer", this::openInAnalyzer));
            buttons.add(button("Export puzzles\u2026", this::export));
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
                    return current != -1 && !solved && !waiting && boards.getTurn(current) == solverSide
                            && ownerOf(current, square) == solverSide;
                }

                @Override
                public Set<Integer> targets(int square) {
                    return legalTargets(current, square);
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

        int[] puzzlesFor(int n) {
            String key = "" + n;
            int[] cached = cache.get(key);
            if (cached != null) return cached;
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < 900900; i++) {
                int r = boards.getResult(i);
                if (boards.getDistance(i) == 2 * n - 1 && (r == 1 || r == 2) && boards.getTurn(i) == r - 1) {
                    found.add(i);
                }
            }
            int[] result = new int[found.size()];
            for (int i = 0; i < result.length; i++) result[i] = found.get(i);
            cache.put(key, result);
            return result;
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
            list = puzzlesFor(randomLength ? randomLength() : selectedLength());
            if (list.length == 0) {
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
            load(list[random.nextInt(list.length)], false, randomLength);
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
            if (solved) setWrapped(feedbackLabel, "Solved! " + gameOverText(current, swap) + "\nPress New puzzle for another.", WIN);
            else if (!waiting) setWrapped(feedbackLabel, "Your move.", Color.DARK_GRAY);
            if (!solutionArea.getText().isEmpty()) showSolution();
            boardPanel.repaint();
        }

        /** Goes back to the puzzle before this one (up to HISTORY_MAX are kept). */
        void previousPuzzle() {
            if (historyPos <= 0) return;
            historyPos--;
            int[] h = history.get(historyPos);
            show(h[0], h[1] == 1, h[2] == 1);
        }

        /** Goes forward again, to the puzzle after this one in the history (after using Previous puzzle). */
        void nextPuzzle() {
            if (historyPos < 0 || historyPos >= history.size() - 1) return;
            historyPos++;
            int[] h = history.get(historyPos);
            show(h[0], h[1] == 1, h[2] == 1);
        }

        /** Loads a position as a new puzzle (kept in the history). The side to move must be winning. */
        void load(int board, boolean isCustom) {
            load(board, isCustom, false);
        }

        void load(int board, boolean isCustom, boolean hideLength) {
            history.add(new int[]{board, isCustom ? 1 : 0, hideLength ? 1 : 0});
            if (history.size() > HISTORY_MAX) history.remove(0);
            historyPos = history.size() - 1;
            if (startBoard != board || isCustom != custom) attemptedCount++;
            show(board, isCustom, hideLength);
        }

        /** Puts a puzzle on the board, from its start. */
        void show(int board, boolean isCustom, boolean hideLength) {
            stopReply();
            startBoard = board;
            current = board;
            custom = isCustom;
            hidden = hideLength && !isCustom;
            line.clear();
            line.add(board);
            previousButton.setEnabled(historyPos > 0);
            nextButton.setEnabled(historyPos >= 0 && historyPos < history.size() - 1);
            solverSide = boards.getTurn(board);
            swap = swapFor(solverSide);
            boardPanel.swapSymbols = swap;
            length = (boards.getDistance(board) + 1) / 2;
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
            setWrapped(infoLabel, custom ? "Custom puzzle from the Analyzer"
                    : hidden ? "Random-length puzzle: find the fastest win. The length is shown once you solve it."
                    : "Puzzle " + board + " of " + String.format("%,d", puzzlesFor(length).length) + " of this length", DRAW);
            setWrapped(feedbackLabel, "Your move. Find the fastest way to get three in a row.", Color.DARK_GRAY);
            solutionArea.setText("");
            updateStats();
        }

        void attempt(int from, int to) {
            int next = boards.applyMove(current, from, to);
            MoveEval eval = evalMove(current, next);
            int movesLeft = (boards.getDistance(current) + 1) / 2;
            boardPanel.highlight = Collections.emptySet();
            if (eval.kind == 1 && boards.getDistance(next) == boards.getDistance(current) - 1) {
                current = next;
                line.add(current);
                boardPanel.setBoard(current);
                boardPanel.lastMove = new int[]{from, to};
                boardPanel.winLine = winningSquares(current);
                if (gameOverText(current) != null) {
                    solved = true;
                    if (!revealed) solvedCount++;
                    String extra = mistakes == 0 ? "No mistakes!" : mistakes + (mistakes == 1 ? " wrong try." : " wrong tries.");
                    if (hidden) setWrapped(titleLabel, side(solverSide, swap) + " to move and win in " + length
                            + (length == 1 ? " move" : " moves"), sideColor(solverSide, swap));
                    setWrapped(feedbackLabel, "Solved! " + gameOverText(current, swap) + "\n" + extra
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
                    int reply = bestMove(current, true);
                    int[] mv = boards.moveBetween(current, reply);
                    current = reply;
                    line.add(current);
                    waiting = false;
                    boardPanel.setBoard(current);
                    boardPanel.lastMove = mv;
                    boardPanel.winLine = winningSquares(current);
                    int left = (boards.getDistance(current) + 1) / 2;
                    setWrapped(feedbackLabel, side(1 - solverSide, swap) + " played " + sq(mv[0]) + "-" + sq(mv[1])
                            + (hidden ? ". Your move." : ". Your move: win in " + left + (left == 1 ? " more move." : " more moves.")),
                            Color.DARK_GRAY);
                });
                replyTimer.setRepeats(false);
                replyTimer.start();
            } else {
                mistakes++;
                boardPanel.badMove = new int[]{from, to};
                String m = sq(from) + "-" + sq(to);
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
            for (MoveEval e : optimalWinningMoves(current)) squares.add(e.from);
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
            List<Integer> line = principalVariation(current, 64);
            sb.append(current == startBoard ? "From the start:\n" : "From here:\n");
            sb.append(lineText(current, line, swap));
            List<MoveEval> firsts = optimalWinningMoves(current);
            if (firsts.size() > 1) {
                sb.append("\n\nOther moves that win just as fast:");
                for (int i = 1; i < firsts.size(); i++) sb.append("\n  ").append(moveText(current, firsts.get(i).next, swap));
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
            if (line.isEmpty() || line.get(line.size() - 1) != current) analyzerScreen.loadPosition(current, swap);
            else analyzerScreen.loadLine(new ArrayList<>(line), swap);
            showScreen("Analyzer");
        }

        void export() {
            list = puzzlesFor(selectedLength());          // always the length chosen in the box (never a hidden one)
            if (list.length == 0) return;
            JFileChooser chooser = new JFileChooser();
            chooser.setSelectedFile(new File("puzzles-win-in-" + selectedLength() + ".csv"));
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            File file = chooser.getSelectedFile();
            try {
                writeCsv(file);
                JOptionPane.showMessageDialog(this, "Saved " + String.format("%,d", list.length) + " puzzles to\n" + file.getAbsolutePath(),
                        "Export", JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
            }
        }

        /** Writes the current puzzle list as CSV: position, side to move, length, correct first moves and a solution line. */
        void writeCsv(File file) throws IOException {
            try (PrintWriter out = new PrintWriter(new FileWriter(file))) {
                out.println("board,x_pieces,o_pieces,to_move,win_in_moves,correct_first_moves,solution");
                for (int b : list) {
                    int[] p = boards.getPieces(b);
                    StringBuilder firsts = new StringBuilder();
                    for (MoveEval e : optimalWinningMoves(b)) {
                        if (firsts.length() > 0) firsts.append(' ');
                        firsts.append(sq(e.from)).append('-').append(sq(e.to));
                    }
                    out.println(b + "," + sq(p[0]) + " " + sq(p[1]) + " " + sq(p[2]) + " " + sq(p[3]) + ","
                            + sq(p[4]) + " " + sq(p[5]) + " " + sq(p[6]) + " " + sq(p[7]) + ","
                            + side(boards.getTurn(b)) + "," + (boards.getDistance(b) + 1) / 2 + ","
                            + firsts + "," + lineText(b, principalVariation(b, 64)).replace("\n", "    "));
                }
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

    // =====================================================================
    // Analyzer
    // =====================================================================

    class AnalyzerScreen extends JPanel {
        class Node {
            final int board;
            final Node parent;
            final int from, to;
            final List<Node> children = new ArrayList<>();
            Node lastChild;

            Node(int board, Node parent) {
                this.board = board;
                this.parent = parent;
                int[] mv = parent == null ? null : boards.moveBetween(parent.board, board);
                from = mv == null ? -1 : mv[0];
                to = mv == null ? -1 : mv[1];
            }

            int depth() {
                return parent == null ? 0 : parent.depth() + 1;
            }
        }

        final BoardPanel boardPanel = new BoardPanel();
        final JLabel turnLabel = wrapLabel(BIG_FONT);
        final JLabel evalLabel = wrapLabel(BIG_FONT);
        final JLabel positionLabel = wrapLabel(SMALL_FONT);
        final JCheckBox showArrow = new JCheckBox("Show best move arrow", true);
        /** Display only: X and O swapped (pieces, colours, text), e.g. to match a puzzle shown that way. */
        final JCheckBox swapBox = new JCheckBox("Show X and O swapped");
        final JCheckBox colorTargets = new JCheckBox("Colour target squares by result", true);
        final JCheckBox editMode = new JCheckBox("Edit mode: drag any piece to any empty square");
        final DefaultTableModel movesModel = new DefaultTableModel(new Object[]{"Move", "Result"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        final JTable movesTable = new JTable(movesModel);
        final JTextArea pvArea = new JTextArea();
        final DefaultListModel<String> lineModel = new DefaultListModel<>();
        final JList<String> lineList = new JList<>(lineModel);
        final List<Node> lineNodes = new ArrayList<>();
        final JTextField boardField = new JTextField(8);
        final JTextField piecesField = new JTextField(22);
        List<MoveEval> evals = new ArrayList<>();
        Node root, current;
        boolean updating;

        AnalyzerScreen() {
            super(new BorderLayout());
            setBackground(BG);
            add(header("Analyzer", "Every move is scored with perfect play. Results count the winner's moves."), BorderLayout.NORTH);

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
            tabs.setAlignmentX(LEFT_ALIGNMENT);
            side.add(tabs);
            add(side, BorderLayout.EAST);

            boardPanel.setController(new BoardController() {
                @Override
                public boolean canPick(int square) {
                    int b = current.board;
                    if (editMode.isSelected()) return ownerOf(b, square) >= 0;
                    return gameOverText(b) == null && ownerOf(b, square) == boards.getTurn(b);
                }

                @Override
                public Set<Integer> targets(int square) {
                    return editMode.isSelected() ? emptySquares(current.board) : legalTargets(current.board, square);
                }

                @Override
                public void moved(int from, int to) {
                    int next = boards.applyMove(current.board, from, to);
                    if (editMode.isSelected()) setRoot(next);
                    else playMove(next);
                }

                @Override
                public Color targetColor(int from, int to) {
                    if (editMode.isSelected() || !colorTargets.isSelected()) return null;
                    return evalMove(current.board, boards.applyMove(current.board, from, to)).color();
                }
            });
            setRoot(boards.getStartBoard());
        }

        private JComponent movesTab() {
            JPanel panel = new JPanel(new BorderLayout(0, 6));
            panel.setBorder(new EmptyBorder(6, 6, 6, 6));
            JPanel options = new JPanel(new GridLayout(2, 1));
            showArrow.addActionListener(e -> refresh());
            colorTargets.addActionListener(e -> boardPanel.repaint());
            options.add(showArrow);
            swapBox.setToolTipText("Display only: X pieces are drawn as O and the other way round. "
                    + "Turned on automatically when you open a puzzle that was shown swapped.");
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
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                    Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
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
                    if (e.getClickCount() == 2 && row >= 0 && row < evals.size()) playMove(evals.get(row).next);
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

            JPanel boardRow = new JPanel(new BorderLayout(6, 0));
            boardRow.add(new JLabel("Board number (0-900899):"), BorderLayout.WEST);
            boardRow.add(boardField, BorderLayout.CENTER);
            boardRow.add(button("Go", this::gotoBoardNumber), BorderLayout.EAST);
            boardField.addActionListener(e -> gotoBoardNumber());
            addRow(panel, boardRow);

            JLabel piecesLabel = new JLabel("Pieces (4 X squares, then 4 O squares):");
            addRow(panel, piecesLabel);
            JPanel piecesRow = new JPanel(new BorderLayout(6, 0));
            piecesRow.add(piecesField, BorderLayout.CENTER);
            piecesRow.add(button("Set", this::setPieces), BorderLayout.EAST);
            piecesField.addActionListener(e -> setPieces());
            addRow(panel, piecesRow);
            JLabel example = new JLabel("<html>e.g. <tt>X: B4 D4 A1 C1  O: A4 C4 B1 D1</tt> or <tt>2,4,13,15,1,3,14,16</tt></html>");
            example.setFont(SMALL_FONT);
            example.setForeground(DRAW);
            addRow(panel, example);

            editMode.addActionListener(e -> {
                boardPanel.clearSelection();
                refresh();
            });
            addRow(panel, editMode);

            JLabel note = new JLabel("<html>Whose turn it is follows from where the pieces stand: every move changes the colour "
                    + "parity of the pieces, so X is to move exactly when that parity is even. It can't be set separately.</html>");
            note.setFont(SMALL_FONT);
            note.setForeground(DRAW);
            addRow(panel, note);

            JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
            buttons.add(button("Starting position", () -> setRoot(boards.getStartBoard())));
            buttons.add(button("Practice as puzzle", this::practiceAsPuzzle));
            addRow(panel, buttons);
            panel.add(Box.createVerticalGlue());
            return panel;
        }

        // ----- tree operations -----
        void setRoot(int board) {
            root = new Node(board, null);
            current = root;
            refresh();
        }

        void loadPosition(int board) {
            loadPosition(board, false);
        }

        /** Opens a position; swap shows it with X and O swapped, as the screen it came from did. */
        void loadPosition(int board, boolean swap) {
            editMode.setSelected(false);
            swapBox.setSelected(swap);
            setRoot(board);
        }

        void loadLine(List<Integer> line) {
            loadLine(line, false);
        }

        void loadLine(List<Integer> line, boolean swap) {
            editMode.setSelected(false);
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

        void playMove(int next) {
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
            if (current.parent != null) {
                current = current.parent;
                refresh();
            }
        }

        void forward() {
            Node next = current.lastChild != null ? current.lastChild : (current.children.isEmpty() ? null : current.children.get(0));
            if (next != null) {
                current.lastChild = next;
                current = next;
                refresh();
            }
        }

        void first() {
            current = root;
            refresh();
        }

        void last() {
            while (current.lastChild != null || !current.children.isEmpty()) {
                Node next = current.lastChild != null ? current.lastChild : current.children.get(0);
                current.lastChild = next;
                current = next;
            }
            refresh();
        }

        void playBest() {
            if (editMode.isSelected()) return;
            int best = bestMove(current.board, false);
            if (best != -1) playMove(best);
        }

        void deleteAfter() {
            current.children.clear();
            current.lastChild = null;
            refresh();
        }

        void gotoBoardNumber() {
            try {
                int b = Integer.parseInt(boardField.getText().trim());
                if (b < 0 || b >= 900900) throw new NumberFormatException();
                setRoot(b);
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter a board number between 0 and 900899.", "Board number",
                        JOptionPane.WARNING_MESSAGE);
            }
        }

        void setPieces() {
            try {
                setRoot(boards.peiceSpotsToBoardNumber(parsePieces(piecesField.getText())));
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Pieces", JOptionPane.WARNING_MESSAGE);
            }
        }

        void practiceAsPuzzle() {
            int b = current.board;
            int turn = boards.getTurn(b);
            if (gameOverText(b) != null || boards.getResult(b) != turn + 1) {
                JOptionPane.showMessageDialog(this, "A puzzle needs a position where the side to move can force a win.\n"
                        + "This position: " + resultText(b, swapBox.isSelected()) + ".", "Practice as puzzle", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            puzzleScreen.load(b, true);
            showScreen("Puzzles");
        }

        // ----- display -----
        void refresh() {
            updating = true;
            int b = current.board;
            boolean sw = swapBox.isSelected();
            boardPanel.swapSymbols = sw;
            boardPanel.setBoard(b);
            boardPanel.lastMove = current.from == -1 ? null : new int[]{current.from, current.to};
            boardPanel.winLine = winningSquares(b);
            boardPanel.arrowColor = new Color(28, 135, 68, 170);
            evals = evaluateMoves(b);
            boardPanel.arrow = (showArrow.isSelected() && !editMode.isSelected() && !evals.isEmpty())
                    ? new int[]{evals.get(0).from, evals.get(0).to} : null;

            String over = gameOverText(b);
            int turn = boards.getTurn(b);
            if (editMode.isSelected()) {
                setWrapped(turnLabel, "Editing position (" + side(turn, sw) + " to move)", ACCENT);
            } else if (over != null) {
                setWrapped(turnLabel, "Game over", ACCENT);
            } else {
                setWrapped(turnLabel, side(turn, sw) + " to move", sideColor(turn, sw));
            }
            setWrapped(evalLabel, resultText(b, sw), over != null ? ACCENT : resultColor(b, sw));
            setWrapped(positionLabel, "Board " + b + "    " + piecesText(b) + (sw ? "  (real sides)" : ""), DRAW);

            movesModel.setRowCount(0);
            for (MoveEval e : evals) movesModel.addRow(new Object[]{moveText(b, e.next, sw), e.resultLabel()});

            if (over != null) {
                pvArea.setText("The game is over.");
            } else if (boards.getResult(b) == 0) {
                pvArea.setText(lineText(b, principalVariation(b, 8), sw) + "  \u2026\n(drawn: neither side can force a win)");
            } else {
                pvArea.setText(lineText(b, principalVariation(b, 64), sw));
            }
            pvArea.setCaretPosition(0);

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
                    text = "Start  (board " + node.board + ")";
                } else {
                    int d = node.depth();
                    String branches = node.parent.children.size() > 1 ? "  [" + node.parent.children.size() + " branches]" : "";
                    text = String.format("%3d. %s", d, moveText(node.parent.board, node.board, sw)) + branches;
                }
                lineModel.addElement(text);
            }
            lineList.setSelectedIndex(selectedIndex);
            lineList.ensureIndexIsVisible(selectedIndex);
            boardField.setText(String.valueOf(b));
            piecesField.setText(piecesText(b));
            updating = false;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(GameGUI::new);
    }
}
