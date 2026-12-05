import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Play screen for the Game3D variants: the cube games (4x4x4, 3x3x3) get a rotatable 3D view and the flat 7x7
 * game gets an ordinary 2D board. Two players or against the computer,
 * and an analysis panel (from Game3D.Solver) that can be shown or hidden.
 *
 * In the view: click one of your pieces and then a highlighted cell (or drag the piece onto it).
 * Drag empty space (or right-drag anywhere) to rotate, scroll to zoom, arrow keys also rotate.
 */
public class Play3DScreen extends JPanel {

    /** How a piece is drawn. 4x4x4: colour i uses style i. X/O games: X uses STYLE_X, O uses STYLE_O. */
    static final int STYLE_CUBE = 0, STYLE_SPHERE = 1, STYLE_SPIKY = 2, STYLE_TETRA = 3, STYLE_X = 4, STYLE_O = 5;
    static final Color[] STYLE_COLORS = {
            new Color(214, 50, 44), new Color(40, 98, 214), new Color(36, 156, 72), new Color(236, 186, 24),
            new Color(205, 45, 40), new Color(36, 90, 200)};
    static final Color BRICK_COLOR = new Color(168, 82, 52);

    static int styleOf(Game3D.Variant v, int color) {
        return v.colorsPerPlayer == 1 ? STYLE_X + color : color;
    }
    static final Color BG = new Color(246, 244, 239);
    static final Color VIEW_BG = new Color(244, 245, 248);
    static final Color ACCENT = new Color(38, 58, 108);
    static final Color WIN_C = new Color(28, 135, 68);
    static final Color LOSS_C = new Color(190, 48, 43);
    static final Color NEUTRAL_C = new Color(100, 100, 100);
    static final Font BIG_FONT = new Font("SansSerif", Font.BOLD, 18);
    static final Font BODY_FONT = new Font("SansSerif", Font.PLAIN, 14);
    static final Font BOLD_FONT = new Font("SansSerif", Font.BOLD, 14);
    static final Font SMALL_FONT = new Font("SansSerif", Font.PLAIN, 12);
    static final Font MONO_FONT = new Font("Monospaced", Font.PLAIN, 13);

    final Game3D.Variant variant;
    final BoardView view;
    final List<Game3D> history = new ArrayList<>();
    final List<Integer> moves = new ArrayList<>();   // moves.get(i) leads from history i to i + 1
    int index;

    final JLabel turnLabel = new JLabel(" ");
    final JLabel statusLabel = new JLabel(" ");
    final JComboBox<String> opponent = new JComboBox<>(new String[]{
            "Two players", "Computer plays Green + Yellow", "Computer plays Red + Blue"});
    final JComboBox<String> strength = new JComboBox<>(new String[]{
            "Quick (0.5 s per move)", "Normal (1.5 s per move)", "Strong (4 s per move)"});
    final JButton undoButton = button("Undo", this::undo);
    final JButton redoButton = button("Redo", this::redo);
    final JSlider spreadSlider = new JSlider(0, 100, 30);
    final JComboBox<String> focusBox = new JComboBox<>();
    final JCheckBox showAnalysis = new JCheckBox("Show analysis");
    final JPanel analysisPanel = new JPanel(new BorderLayout(0, 6));
    final JLabel evalLabel = new JLabel(" ");
    final JLabel searchLabel = new JLabel(" ");
    final DefaultTableModel analysisModel = new DefaultTableModel(new Object[]{"Move", "Result"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    final JTable analysisTable = new JTable(analysisModel);
    final List<Color> analysisColors = new ArrayList<>();
    final List<Integer> analysisMoves = new ArrayList<>();
    final JTextArea bestLineArea = new JTextArea(3, 20);
    final JTextArea moveList = new JTextArea();

    final Game3D.Solver computerSolver = new Game3D.Solver();
    final Game3D.Solver analysisSolver = new Game3D.Solver();
    final ExecutorService computerThread;
    final ExecutorService analysisThread;
    /** Bumped whenever the position changes, so results from older searches are ignored. */
    volatile int generation;

    public Play3DScreen(Game3D.Variant variant, JComponent header) {
        super(new BorderLayout());
        this.variant = variant;
        view = variant.depth == 1 ? new View2D() : new View3D();
        computerThread = Executors.newSingleThreadExecutor(daemon(variant.name + " computer"));
        analysisThread = Executors.newSingleThreadExecutor(daemon(variant.name + " analysis"));
        int n = variant.n;
        focusBox.addItem("Show everything");
        for (int i = 0; i < n; i++) focusBox.addItem("Layer " + (i + 1) + (i == 0 ? " (bottom)" : i == n - 1 ? " (top)" : ""));
        for (int i = 0; i < n; i++) focusBox.addItem("Row " + (i + 1) + (i == 0 ? " (front)" : i == n - 1 ? " (back)" : ""));
        for (int i = 0; i < n; i++) focusBox.addItem("Column " + (char) ('A' + i));
        setBackground(BG);
        if (header != null) add(header, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);

        JPanel side = new ScrollablePanel();
        side.setBackground(BG);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(new EmptyBorder(14, 8, 12, 16));

        turnLabel.setFont(BIG_FONT);
        statusLabel.setFont(BODY_FONT);
        addRow(side, turnLabel);
        addRow(side, statusLabel);

        // Game controls: no boxes, and the computer speed only appears when a computer is playing
        JPanel buttons = new JPanel(new GridLayout(1, 3, 6, 0));
        buttons.setOpaque(false);
        buttons.add(button("New game", this::newGame));
        buttons.add(undoButton);
        buttons.add(redoButton);
        addRow(side, buttons);
        addRow(side, opponent);
        addRow(side, strength);
        strength.setVisible(false);

        if (view instanceof View3D) {
            View3D v3d = (View3D) view;
            spreadSlider.setOpaque(false);
            JPanel spreadRow = new JPanel(new BorderLayout(8, 0));
            spreadRow.setOpaque(false);
            spreadRow.add(smallLabel("Spread"), BorderLayout.WEST);
            spreadRow.add(spreadSlider, BorderLayout.CENTER);
            JPanel focusRow = new JPanel(new BorderLayout(8, 0));
            focusRow.setOpaque(false);
            focusRow.add(smallLabel("Show"), BorderLayout.WEST);
            focusRow.add(focusBox, BorderLayout.CENTER);
            focusRow.add(button("Reset view", v3d::resetView), BorderLayout.EAST);
            JPanel viewControls = new JPanel(new GridLayout(0, 1, 0, 4));
            viewControls.setOpaque(false);
            viewControls.add(spreadRow);
            viewControls.add(focusRow);
            JLabel tip = smallLabel("Drag to rotate, scroll to zoom.");
            tip.setForeground(NEUTRAL_C);
            viewControls.add(tip);
            addRow(side, section("View", viewControls));
            spreadSlider.addChangeListener(e -> {
                v3d.spread = spreadSlider.getValue() / 100.0 * 1.4;
                v3d.repaint();
            });
            v3d.spread = spreadSlider.getValue() / 100.0 * 1.4;
            focusBox.addActionListener(e -> {
                int i = focusBox.getSelectedIndex();
                v3d.focusAxis = i == 0 ? -1 : i <= n ? 2 : i <= 2 * n ? 1 : 0;
                v3d.focusIndex = i == 0 ? 0 : (i - 1) % n;
                v3d.clearSelection();
            });
        }

        showAnalysis.setOpaque(false);
        showAnalysis.setFont(BOLD_FONT);
        showAnalysis.setForeground(ACCENT);
        addRow(side, showAnalysis);
        buildAnalysisPanel();
        analysisPanel.setVisible(false);
        side.add(analysisPanel);

        moveList.setEditable(false);
        moveList.setFont(MONO_FONT);
        moveList.setMargin(new Insets(6, 8, 6, 8));
        JScrollPane movesScroll = plainScroll(moveList);
        movesScroll.setPreferredSize(new Dimension(300, 120));
        JPanel movesSection = section("Moves", movesScroll);
        movesSection.setAlignmentX(LEFT_ALIGNMENT);
        side.add(movesSection);

        JScrollPane sideScroll = new JScrollPane(side, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sideScroll.setBorder(null);
        sideScroll.setPreferredSize(new Dimension(380, 10));
        sideScroll.getVerticalScrollBar().setUnitIncrement(16);
        add(sideScroll, BorderLayout.EAST);

        opponent.setSelectedIndex(0);
        strength.setSelectedIndex(1);
        opponent.addActionListener(e -> {
            strength.setVisible(opponent.getSelectedIndex() != 0);
            side.revalidate();
            generation++;
            refresh();
            maybeComputerMove();
        });
        showAnalysis.addActionListener(e -> {
            analysisPanel.setVisible(showAnalysis.isSelected());
            side.revalidate();
            refresh();
        });

        view.controller = new BoardView.Controller() {
            @Override
            public boolean canPick(int cell) {
                Game3D p = current();
                int col = p.colorAt(cell);
                return col >= 0 && variant.playerOf(col) == p.turn && overText() == null && !computerToMove();
            }

            @Override
            public void moved(int from, int to) {
                Game3D p = current();
                playMove(Game3D.encode(from, to, p.colorAt(from)));
            }
        };
        newGame();
    }

    static java.util.concurrent.ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
    }

    private void buildAnalysisPanel() {
        analysisPanel.setOpaque(false);
        analysisPanel.setAlignmentX(LEFT_ALIGNMENT);
        JPanel top = new JPanel(new GridLayout(0, 1));
        top.setOpaque(false);
        evalLabel.setFont(BOLD_FONT);
        searchLabel.setFont(SMALL_FONT);
        searchLabel.setForeground(NEUTRAL_C);
        top.add(evalLabel);
        top.add(searchLabel);
        analysisPanel.add(top, BorderLayout.NORTH);

        analysisTable.setFont(BODY_FONT);
        analysisTable.setRowHeight(22);
        analysisTable.setTableHeader(null);          // the columns speak for themselves
        analysisTable.setShowGrid(false);
        analysisTable.setIntercellSpacing(new Dimension(0, 0));
        analysisTable.setToolTipText("Click a move to show it as an arrow; double-click to play it.");
        analysisTable.getColumnModel().getColumn(0).setPreferredWidth(190);
        analysisTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
                if (!sel && row < analysisColors.size()) c.setForeground(col == 1 ? analysisColors.get(row) : Color.DARK_GRAY);
                setFont(col == 1 ? BOLD_FONT : BODY_FONT);
                return c;
            }
        });
        analysisTable.getSelectionModel().addListSelectionListener(e -> {
            int row = analysisTable.getSelectedRow();
            if (!e.getValueIsAdjusting() && row >= 0 && row < analysisMoves.size()) {
                view.arrowMove = analysisMoves.get(row);
                view.repaint();
            }
        });
        analysisTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = analysisTable.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && row < analysisMoves.size() && view.controller.canPick(Game3D.moveFrom(analysisMoves.get(row)))) {
                    playMove(analysisMoves.get(row));
                }
            }
        });
        JScrollPane tableScroll = plainScroll(analysisTable);
        tableScroll.setPreferredSize(new Dimension(300, 170));
        analysisPanel.add(tableScroll, BorderLayout.CENTER);

        bestLineArea.setEditable(false);
        bestLineArea.setFont(MONO_FONT);
        bestLineArea.setLineWrap(true);
        bestLineArea.setWrapStyleWord(true);
        bestLineArea.setMargin(new Insets(4, 6, 4, 6));
        JScrollPane lineScroll = plainScroll(bestLineArea);
        lineScroll.setPreferredSize(new Dimension(300, 70));
        analysisPanel.add(section("Best line", lineScroll), BorderLayout.SOUTH);
        analysisPanel.setBorder(new EmptyBorder(0, 0, 10, 0));
        analysisPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 360));
    }

    // ---------------------------------------------------------------- game flow

    Game3D current() {
        return history.get(index);
    }

    void newGame() {
        generation++;
        computerSolver.stop();
        history.clear();
        moves.clear();
        history.add(Game3D.start(variant));
        index = 0;
        refresh();
        maybeComputerMove();
    }

    void playMove(int move) {
        generation++;
        computerSolver.stop();
        while (history.size() > index + 1) {
            history.remove(history.size() - 1);
            moves.remove(moves.size() - 1);
        }
        Game3D next = current().copy();
        next.make(move);
        history.add(next);
        moves.add(move);
        index++;
        refresh();
        maybeComputerMove();
    }

    void undo() {
        generation++;
        computerSolver.stop();
        if (index == 0) return;
        index--;
        while (index > 0 && computerToMove()) index--;
        refresh();
        maybeComputerMove();
    }

    void redo() {
        generation++;
        computerSolver.stop();
        if (index >= history.size() - 1) return;
        index++;
        while (index < history.size() - 1 && computerToMove()) index++;
        refresh();
        maybeComputerMove();
    }

    boolean computerToMove() {
        int o = opponent.getSelectedIndex();
        if (o == 0) return false;
        int computerPlayer = o == 1 ? 1 : 0;
        return current().turn == computerPlayer;
    }

    long[] previousHashes() {
        long[] h = new long[index];
        for (int i = 0; i < index; i++) h[i] = history.get(i).hash;
        return h;
    }

    int repetitions() {
        int count = 0;
        for (int i = 0; i <= index; i++) if (history.get(i).hash == current().hash) count++;
        return count;
    }

    /** Why the game is over, or null. */
    String overText() {
        Game3D p = current();
        long lines = p.completedLines();
        if (lines != 0) {
            int col = p.colorAt(Long.numberOfTrailingZeros(lines));
            String inARow = variant.lineLength == 4 ? " has four in a row \u2014 " : " has three in a row \u2014 ";
            return variant.colorNames[col] + inARow + variant.playerNames[variant.playerOf(col)] + " wins!";
        }
        if (p.legalMoves().length == 0) {
            return variant.playerNames[p.turn] + " has no legal moves \u2014 " + variant.playerNames[1 - p.turn] + " wins!";
        }
        if (repetitions() >= 3) return "Draw \u2014 the same position came up three times.";
        return null;
    }

    void maybeComputerMove() {
        if (overText() != null || !computerToMove()) return;
        final int gen = generation;
        final Game3D pos = current().copy();
        final long[] hashes = previousHashes();
        final long time = new long[]{500, 1500, 4000}[strength.getSelectedIndex()];
        computerThread.submit(() -> {
            if (gen != generation) return;
            long start = System.currentTimeMillis();
            computerSolver.setGameHistory(hashes);
            Game3D.Solver.Result r = computerSolver.search(pos, time, 40, false, null);
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed < 400) {
                try {
                    Thread.sleep(400 - elapsed); // so a quick reply is still visible as a separate move
                } catch (InterruptedException ignored) {
                }
            }
            final int move = r.bestMove();
            SwingUtilities.invokeLater(() -> {
                if (gen == generation && move != -1 && computerToMove()) playMove(move);
            });
        });
    }

    void refresh() {
        Game3D p = current();
        String over = overText();
        view.setPosition(p, index > 0 ? moves.get(index - 1) : -1);
        view.arrowMove = -1;

        if (over != null) {
            turnLabel.setIcon(null);
            turnLabel.setText("Game over");
            turnLabel.setForeground(ACCENT);
            statusLabel.setText(wrap(over));
            statusLabel.setForeground(ACCENT);
        } else {
            turnLabel.setIcon(playerIcon(p.turn, 26));
            turnLabel.setText(variant.playerNames[p.turn] + " to move");
            turnLabel.setForeground(Color.DARK_GRAY);
            String who = computerToMove() ? "Computer is thinking\u2026"
                    : moveHint(p.turn);
            statusLabel.setText(wrap(who));
            statusLabel.setForeground(Color.DARK_GRAY);
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < index; i++) {
            sb.append(i % 2 == 0 ? String.format("%3d. ", i / 2 + 1) : "     ");
            sb.append(variant.moveText(moves.get(i))).append('\n');
        }
        if (index == 0) sb.append(variant.playerNames[0]).append(" moves first.");
        int ahead = history.size() - 1 - index;
        if (ahead > 0) sb.append("\n(").append(ahead).append(ahead == 1 ? " move" : " moves").append(" to redo)");
        moveList.setText(sb.toString());
        moveList.setCaretPosition(index > 0 && ahead == 0 ? moveList.getDocument().getLength() : 0);
        undoButton.setEnabled(index > 0);
        redoButton.setEnabled(index < history.size() - 1);
        startAnalysis();
    }

    String moveHint(int player) {
        if (variant.colorsPerPlayer == 1) {
            String inARow = variant.lineLength == 4 ? "Four" : "Three";
            return "Move one of your " + variant.colorNames[player] + " pieces. " + inARow + " in a line wins"
                    + (variant.blocked != 0 ? "; nothing can enter the brick." : ".");
        }
        return (player == 0 ? "Move a red cube or a blue sphere." : "Move a green spiky ball or a yellow tetrahedron.")
                + " Three of one colour in a line wins.";
    }

    // ---------------------------------------------------------------- analysis

    void startAnalysis() {
        analysisSolver.stop();
        analysisModel.setRowCount(0);
        analysisColors.clear();
        analysisMoves.clear();
        bestLineArea.setText("");
        if (!showAnalysis.isSelected()) return;
        if (overText() != null) {
            evalLabel.setText("Game over");
            evalLabel.setForeground(ACCENT);
            searchLabel.setText(" ");
            return;
        }
        evalLabel.setText("Thinking\u2026");
        evalLabel.setForeground(NEUTRAL_C);
        searchLabel.setText(" ");
        final int gen = generation;
        final Game3D pos = current().copy();
        final long[] hashes = previousHashes();
        analysisThread.submit(() -> {
            if (gen != generation) return;
            analysisSolver.setGameHistory(hashes);
            analysisSolver.search(pos, 20000, 40, true, r -> SwingUtilities.invokeLater(() -> {
                if (gen == generation && showAnalysis.isSelected()) showResult(pos, r);
            }));
        });
    }

    void showResult(Game3D pos, Game3D.Solver.Result r) {
        int mover = pos.turn;
        int best = r.bestScore();
        if (best >= Game3D.Solver.MATE) {
            int n = movesToWin(best);
            evalLabel.setText(variant.playerNames[mover] + " can force a win in " + n + (n == 1 ? " move" : " moves"));
            evalLabel.setForeground(WIN_C);
        } else if (best <= -Game3D.Solver.MATE) {
            int n = movesToLose(best);
            evalLabel.setText(variant.playerNames[1 - mover] + " can force a win in " + n + (n == 1 ? " move" : " moves"));
            evalLabel.setForeground(LOSS_C);
        } else {
            double v = (mover == 0 ? best : -best) / 100.0;
            String who = Math.abs(v) < 0.2 ? "about even" : (v > 0 ? variant.playerNames[0] : variant.playerNames[1]) + (Math.abs(v) < 0.8 ? " slightly better" : " better");
            evalLabel.setText(String.format("Evaluation %+.2f (%s)", v, who));
            evalLabel.setForeground(Color.DARK_GRAY);
        }
        searchLabel.setText(wrap("Looked " + r.depth + (r.depth == 1 ? " move" : " moves") + " ahead (" + String.format("%,d", r.nodes) + " positions, "
                + String.format("%.1f", r.timeMs / 1000.0) + " s). Positive numbers favour " + variant.playerNames[0] + "."));

        int selected = analysisTable.getSelectedRow();
        analysisModel.setRowCount(0);
        analysisColors.clear();
        analysisMoves.clear();
        for (int i = 0; i < r.moves.length; i++) {
            int s = r.scores[i];
            String text;
            Color c;
            if (s >= Game3D.Solver.MATE) {
                int n = movesToWin(s);
                text = n == 1 ? "Wins now" : "Win in " + n;
                c = WIN_C;
            } else if (s <= -Game3D.Solver.MATE) {
                text = "Loss in " + movesToLose(s);
                c = LOSS_C;
            } else {
                text = String.format("%+.2f", (mover == 0 ? s : -s) / 100.0);
                c = Color.DARK_GRAY;
            }
            analysisModel.addRow(new Object[]{variant.moveText(r.moves[i]), text});
            analysisColors.add(c);
            analysisMoves.add(r.moves[i]);
        }
        if (selected >= 0 && selected < analysisModel.getRowCount()) analysisTable.setRowSelectionInterval(selected, selected);
        view.arrowMove = selected >= 0 && selected < analysisMoves.size() ? analysisMoves.get(selected) : r.bestMove();
        view.repaint();

        StringBuilder line = new StringBuilder();
        for (int m : r.pv) {
            if (line.length() > 0) line.append(",  ");
            line.append(variant.moveText(m));
        }
        if (Math.abs(best) < Game3D.Solver.MATE && !r.pv.isEmpty()) line.append(" \u2026");
        bestLineArea.setText(line.toString());
        bestLineArea.setCaretPosition(0);
    }

    /** Moves (by the side to move) until it completes a line, for a winning score. */
    static int movesToWin(int score) {
        return (Game3D.Solver.WIN - score + 1) / 2;
    }

    /** Moves by the opponent until it completes a line, for a losing score. */
    static int movesToLose(int score) {
        return (Game3D.Solver.WIN + score) / 2;
    }

    // ---------------------------------------------------------------- small UI helpers

    /** A panel that always fits the width of its scroll pane, so nothing is cut off on the right. */
    static class ScrollablePanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return 120;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    static String wrap(String text) {
        return "<html><div style='width:250px'>" + text + "</div></html>";
    }

    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    /** A small heading above its content: no box or border lines. */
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

    /** A scroll pane with no border: a plain white area on the panel background. */
    static JScrollPane plainScroll(JComponent content) {
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Color.WHITE);
        content.setBackground(Color.WHITE);
        return scroll;
    }

    static JLabel smallLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(SMALL_FONT);
        return label;
    }

    static void addRow(JPanel parent, JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        if (!(c instanceof JLabel)) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        parent.add(c);
        parent.add(Box.createVerticalStrut(8));
    }

    /** Small picture of a piece, rendered with the same 3D code as the board. */
    static Icon pieceIcon(int style, int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        View3D.Cam cam = new View3D.Cam(Math.toRadians(-32), Math.toRadians(24), 6, size * 0.5 * 6 / 0.44, size / 2.0, size / 2.0);
        View3D.paintPiece(g, cam, style, 0, 0, 0, 1f, 0, null);
        g.dispose();
        return new ImageIcon(img);
    }

    Icon playerIcon(int player, int size) {
        if (variant.colorsPerPlayer == 1) return pieceIcon(styleOf(variant, player), size);
        Icon a = pieceIcon(styleOf(variant, player * 2), size), b = pieceIcon(styleOf(variant, player * 2 + 1), size);
        BufferedImage img = new BufferedImage(size * 2 + 4, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        a.paintIcon(null, g, 0, 0);
        b.paintIcon(null, g, size + 4, 0);
        g.dispose();
        return new ImageIcon(img);
    }

    // =====================================================================
    // Board views
    // =====================================================================

    /** What the play screen needs from a board view: the 3D cube view or the flat 2D board. */
    abstract static class BoardView extends JPanel {
        interface Controller {
            boolean canPick(int cell);

            void moved(int from, int to);
        }

        Controller controller;
        Game3D.Variant v = Game3D.CUBE4;
        Game3D pos;
        int lastMove = -1;
        int arrowMove = -1;
        int selected = -1;
        Set<Integer> targets = new HashSet<>();
        int hoverCell = -1;

        void setPosition(Game3D p, int lastMove) {
            this.pos = p;
            this.v = p.v;
            this.lastMove = lastMove;
            clearSelection();
        }

        void clearSelection() {
            selected = -1;
            targets = new HashSet<>();
            repaint();
        }

        void select(int cell) {
            selected = cell;
            targets = new HashSet<>();
            long t = v.neighbors[cell] & ~pos.occupied();
            while (t != 0) {
                targets.add(Long.numberOfTrailingZeros(t));
                t &= t - 1;
            }
            repaint();
        }
    }

    static class View3D extends BoardView {

        /** Rotation + perspective projection. World: X right, Y up, Z away from the viewer at yaw 0. */
        static final class Cam {
            final double cosY, sinY, cosP, sinP, dist, f, ox, oy;

            Cam(double yaw, double pitch, double dist, double f, double ox, double oy) {
                cosY = Math.cos(yaw);
                sinY = Math.sin(yaw);
                cosP = Math.cos(pitch);
                sinP = Math.sin(pitch);
                this.dist = dist;
                this.f = f;
                this.ox = ox;
                this.oy = oy;
            }

            /** Direction (no translation) in camera space; camera looks along +z. */
            double[] rot(double x, double y, double z) {
                double xr = x * cosY + z * sinY;
                double zr = -x * sinY + z * cosY;
                double yr = y * cosP + zr * sinP;
                double zz = -y * sinP + zr * cosP;
                return new double[]{xr, yr, zz};
            }

            double[] toCam(double x, double y, double z) {
                double[] r = rot(x, y, z);
                r[2] += dist;
                return r;
            }

            double sx(double[] c) {
                return ox + f * c[0] / c[2];
            }

            double sy(double[] c) {
                return oy - f * c[1] / c[2];
            }
        }

        static final double[] LIGHT = normalize(-0.45, 0.7, -0.55);

        static double[] normalize(double x, double y, double z) {
            double l = Math.sqrt(x * x + y * y + z * z);
            return new double[]{x / l, y / l, z / l};
        }

        // ---- state ----
        double yaw, pitch, zoom = 1;
        double spread = 0.4;
        int focusAxis = -1, focusIndex;

        // per-frame data for picking
        final List<Pick> picks = new ArrayList<>();
        private Cam cam;
        private double zNear, zFar;

        // mouse state
        private Point pressPoint, lastPoint, dragPoint;
        private boolean rotating, pieceDrag, rightButton;
        private int dragFrom = -1;

        static final class Pick {
            final int cell;
            final boolean target;
            final double x, y, r, depth;

            Pick(int cell, boolean target, double x, double y, double r, double depth) {
                this.cell = cell;
                this.target = target;
                this.x = x;
                this.y = y;
                this.r = r;
                this.depth = depth;
            }
        }

        private static final class Item {
            final double depth;
            final Runnable paint;

            Item(double depth, Runnable paint) {
                this.depth = depth;
                this.paint = paint;
            }
        }

        View3D() {
            setBackground(VIEW_BG);
            setPreferredSize(new Dimension(600, 600));
            setFocusable(true);
            resetView();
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
                    Pick p = pickAt(e.getPoint());
                    int h = p == null ? -1 : p.cell;
                    if (h != hoverCell) {
                        hoverCell = h;
                        repaint();
                    }
                    setCursor(Cursor.getPredefinedCursor(p != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    zoom = Math.max(0.5, Math.min(2.6, zoom * Math.pow(1.1, -e.getPreciseWheelRotation())));
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    double step = Math.toRadians(6);
                    switch (e.getKeyCode()) {
                        case KeyEvent.VK_LEFT: yaw += step; break;
                        case KeyEvent.VK_RIGHT: yaw -= step; break;
                        case KeyEvent.VK_UP: pitch = clampPitch(pitch + step); break;
                        case KeyEvent.VK_DOWN: pitch = clampPitch(pitch - step); break;
                        case KeyEvent.VK_ESCAPE: clearSelection(); break;
                        default: return;
                    }
                    repaint();
                }
            });
        }

        static double clampPitch(double p) {
            return Math.max(Math.toRadians(-85), Math.min(Math.toRadians(85), p));
        }

        void resetView() {
            yaw = Math.toRadians(-32);
            pitch = Math.toRadians(26);
            zoom = 1;
            repaint();
        }

        void topView() {
            yaw = 0;
            pitch = Math.toRadians(85);
            repaint();
        }

        @Override
        void clearSelection() {
            pieceDrag = false;
            dragFrom = -1;
            super.clearSelection();
        }

        boolean inFocus(int cell) {
            if (focusAxis < 0) return true;
            int k = focusAxis == 0 ? v.cx(cell) : focusAxis == 1 ? v.cy(cell) : v.cz(cell);
            return k == focusIndex;
        }

        // ---- mouse ----
        private void press(MouseEvent e) {
            requestFocusInWindow();
            pressPoint = lastPoint = e.getPoint();
            rightButton = SwingUtilities.isRightMouseButton(e);
            rotating = false;
            pieceDrag = false;
            dragFrom = -1;
            if (!rightButton) {
                Pick p = pickAt(e.getPoint());
                if (p != null && !p.target) dragFrom = p.cell;
            }
        }

        private void drag(MouseEvent e) {
            if (pressPoint == null) return;
            if (!rotating && !pieceDrag && pressPoint.distance(e.getPoint()) > 5) {
                if (dragFrom != -1) {
                    pieceDrag = true;
                    select(dragFrom);
                } else {
                    rotating = true;
                }
            }
            if (rotating) {
                yaw -= (e.getX() - lastPoint.x) * 0.009;
                pitch = clampPitch(pitch + (e.getY() - lastPoint.y) * 0.009);
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            } else if (pieceDrag) {
                dragPoint = e.getPoint();
                Pick p = pickAt(e.getPoint());
                hoverCell = p != null && p.target ? p.cell : -1;
            }
            lastPoint = e.getPoint();
            repaint();
        }

        private void release(MouseEvent e) {
            if (pressPoint == null) return;
            if (pieceDrag) {
                Pick p = pickAt(e.getPoint());
                int from = dragFrom;
                pieceDrag = false;
                dragPoint = null;
                dragFrom = -1;
                if (p != null && p.target && from != -1) {
                    clearSelection();
                    controller.moved(from, p.cell);
                    pressPoint = null;
                    return;
                }
            } else if (!rotating && !rightButton) {
                click(e.getPoint());
            }
            pressPoint = null;
            rotating = false;
            setCursor(Cursor.getDefaultCursor());
            repaint();
        }

        private void click(Point pt) {
            Pick p = pickAt(pt);
            if (p == null) {
                clearSelection();
            } else if (p.target) {
                int from = selected;
                clearSelection();
                controller.moved(from, p.cell);
            } else if (p.cell == selected) {
                clearSelection();
            } else {
                select(p.cell);
            }
        }

        /** The nearest pickable thing under the point: one of the mover's pieces, or a highlighted target cell. */
        Pick pickAt(Point pt) {
            Pick best = null;
            for (Pick p : picks) {
                if (Point2D.distance(p.x, p.y, pt.x, pt.y) <= p.r && (best == null || p.depth < best.depth)) best = p;
            }
            return best;
        }

        // ---- geometry ----
        double spacing() {
            return 1 + spread;
        }

        /** World position of a (possibly fractional) cell coordinate. Layers (z) go up the screen. */
        double[] world(double x, double y, double z) {
            double s = spacing();
            double mid = (v.n - 1) / 2.0;
            return new double[]{(x - mid) * s, (z - mid) * s, (y - mid) * s};
        }

        double[] world(int cell) {
            return world(v.cx(cell), v.cy(cell), v.cz(cell));
        }

        float fade(double depth) {
            return (float) Math.max(0, Math.min(1, (depth - zNear) / (zFar - zNear)));
        }

        // ---- painting ----
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            int w = getWidth(), h = getHeight();
            g.setPaint(new GradientPaint(0, 0, new Color(250, 251, 253), 0, h, new Color(226, 229, 236)));
            g.fillRect(0, 0, w, h);
            picks.clear();
            if (pos == null) return;

            double half = (v.n - 1) / 2.0 * spacing() + 0.6;
            double radius = half * Math.sqrt(3);
            double dist = radius * 3.0;
            double f = zoom * 0.47 * Math.min(w, h) * Math.sqrt(dist * dist - radius * radius) / radius;
            cam = new Cam(yaw, pitch, dist, f, w / 2.0, h / 2.0 + 6);
            zNear = dist - radius * 0.75;
            zFar = dist + radius * 0.75;

            List<Item> items = new ArrayList<>();
            addGrid(g, items, half);
            addCells(g, items);
            items.sort((a, b) -> Double.compare(b.depth, a.depth)); // far to near (painter's algorithm)
            paintLabels(g);   // under everything, so pieces are never covered by a label
            for (Item it : items) it.paint.run();

            paintWinLines(g);
            if (arrowMove != -1) paintArrow(g, arrowMove);
            if (pieceDrag && dragPoint != null && selected != -1) {
                Cam dragCam = new Cam(yaw, pitch, dist, f, dragPoint.x, dragPoint.y);
                paintPiece(g, dragCam, styleOf(v, pos.colorAt(selected)), 0, 0, 0, 0.85f, 0, null);
            }
            g.dispose();
        }

        private void addGrid(Graphics2D g, List<Item> items, double half) {
            // Lines through the cell centres: pieces move along these
            for (int axis = 0; axis < 3; axis++) {
                for (int u = 0; u < v.n; u++) {
                    for (int w = 0; w < v.n; w++) {
                        for (int k = 0; k < v.n - 1; k++) {
                            int a = cellOnAxis(axis, u, w, k), b = cellOnAxis(axis, u, w, k + 1);
                            if (v.isBlocked(a) || v.isBlocked(b)) continue; // no grid line into the brick
                            boolean focused = inFocus(a) && inFocus(b);
                            double[] pa = world(a), pb = world(b);
                            double[] ca = cam.toCam(pa[0], pa[1], pa[2]), cb = cam.toCam(pb[0], pb[1], pb[2]);
                            double depth = (ca[2] + cb[2]) / 2;
                            items.add(new Item(depth + 0.05, () -> {
                                float t = fade(depth);
                                int alpha = focusAxis >= 0 && !focused ? 12 : (int) (80 - 45 * t);
                                g.setColor(new Color(120, 126, 142, alpha));
                                g.setStroke(new BasicStroke(1.1f));
                                g.draw(new Line2D.Double(cam.sx(ca), cam.sy(ca), cam.sx(cb), cam.sy(cb)));
                            }));
                        }
                    }
                }
            }
        }

        int cellOnAxis(int axis, int u, int w, int k) {
            return axis == 0 ? v.cell(k, u, w) : axis == 1 ? v.cell(u, k, w) : v.cell(u, w, k);
        }

        private void addCells(Graphics2D g, List<Item> items) {
            final int lastFrom = lastMove == -1 ? -1 : Game3D.moveFrom(lastMove);
            final int lastTo = lastMove == -1 ? -1 : Game3D.moveTo(lastMove);
            for (int c = 0; c < v.cells; c++) {
                final int cell = c;
                double[] p = world(c);
                double[] cc = cam.toCam(p[0], p[1], p[2]);
                double depth = cc[2];
                double sx = cam.sx(cc), sy = cam.sy(cc);
                double scale = cam.f / depth;
                int color = pos.colorAt(c);
                boolean focused = inFocus(c);
                if (v.isBlocked(c)) {
                    items.add(new Item(depth, () -> paintBrick(g, cam, p[0], p[1], p[2], focused ? 1f : 0.2f, fade(depth) * 0.4f)));
                } else if (color >= 0) {
                    boolean pickable = focused && controller != null && controller.canPick(c);
                    if (pickable) picks.add(new Pick(c, false, sx, sy, 0.36 * scale, depth));
                    items.add(new Item(depth, () -> {
                        float t = fade(depth);
                        float alpha = focused ? 1f : 0.13f;
                        // last move: a soft glow behind the piece instead of another outline
                        if (cell == lastTo && focused) halo(g, sx, sy, 0.46 * scale, new Color(255, 200, 40, 90));
                        if (cell == selected) halo(g, sx, sy, 0.72 * scale, new Color(255, 180, 0, 230));
                        paintPiece(g, cam, styleOf(v, color), p[0], p[1], p[2], alpha, focused ? t * 0.45f : 0, VIEW_BG);
                    }));
                } else if (targets.contains(c)) {
                    picks.add(new Pick(c, true, sx, sy, 0.34 * scale, depth));
                    int moverColor = pos.colorAt(selected);
                    items.add(new Item(depth, () -> {
                        boolean hot = cell == hoverCell;
                        halo(g, sx, sy, 0.6 * scale, new Color(30, 170, 80, hot ? 210 : 150));
                        paintPiece(g, cam, styleOf(v, moverColor), p[0], p[1], p[2], hot ? 0.8f : 0.45f, 0, null);
                    }));
                } else {
                    items.add(new Item(depth, () -> {
                        if (!focused) return;
                        float t = fade(depth);
                        if (cell == lastFrom) halo(g, sx, sy, 0.2 * scale, new Color(255, 200, 40, 110));
                        double r = Math.max(1.8, 0.045 * scale);
                        g.setColor(new Color(110, 116, 134, (int) (130 - 70 * t)));
                        g.fill(new Ellipse2D.Double(sx - r, sy - r, 2 * r, 2 * r));
                    }));
                }
            }
        }

        /** A soft filled glow (no outline) used for highlights. */
        static void halo(Graphics2D g, double x, double y, double r, Color c) {
            Color clear = new Color(c.getRed(), c.getGreen(), c.getBlue(), 0);
            g.setPaint(new RadialGradientPaint(new Point2D.Double(x, y), (float) r, new float[]{0.55f, 1f}, new Color[]{c, clear}));
            g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
        }

        private void paintLabels(Graphics2D g) {
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            FontMetrics fm = g.getFontMetrics();
            // Just outside the frame: columns along the front bottom edge, rows along the right bottom edge,
            // layers up the front left edge
            double half = (v.n - 1) / 2.0 * spacing() + 0.6, out = half + 0.35;
            for (int i = 0; i < v.n; i++) {
                double[] p = world(i, i, i);
                label(g, fm, String.valueOf((char) ('A' + i)), new double[]{p[0], -half, -out});
                label(g, fm, String.valueOf(i + 1), new double[]{out, -half, p[2]});
                label(g, fm, "L" + (i + 1), new double[]{-out, p[1], -out});
            }
        }

        private void label(Graphics2D g, FontMetrics fm, String text, double[] p) {
            double[] c = cam.toCam(p[0], p[1], p[2]);
            float t = fade(c[2]);
            g.setColor(new Color(70, 76, 95, (int) (230 - 120 * t)));
            g.drawString(text, (float) (cam.sx(c) - fm.stringWidth(text) / 2.0), (float) (cam.sy(c) + fm.getAscent() / 2.0 - 1));
        }

        private void paintWinLines(Graphics2D g) {
            for (int col = 0; col < pos.bb.length; col++) {
                for (long L : v.lineMask) {
                    if ((pos.bb[col] & L) != L) continue;
                    double[] a = world(Long.numberOfTrailingZeros(L)), b = world(63 - Long.numberOfLeadingZeros(L));
                    double[] ca = cam.toCam(a[0], a[1], a[2]), cb = cam.toCam(b[0], b[1], b[2]);
                    // one soft band through the winning pieces
                    g.setStroke(new BasicStroke((float) (0.22 * cam.f / ca[2]), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(new Color(255, 205, 0, 110));
                    g.draw(new Line2D.Double(cam.sx(ca), cam.sy(ca), cam.sx(cb), cam.sy(cb)));
                }
            }
        }

        private void paintArrow(Graphics2D g, int move) {
            double[] a = world(Game3D.moveFrom(move)), b = world(Game3D.moveTo(move));
            double[] ca = cam.toCam(a[0], a[1], a[2]), cb = cam.toCam(b[0], b[1], b[2]);
            double x1 = cam.sx(ca), y1 = cam.sy(ca), x2 = cam.sx(cb), y2 = cam.sy(cb);
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len < 1) return;
            double ux = (x2 - x1) / len, uy = (y2 - y1) / len;
            double head = Math.max(12, Math.min(26, len * 0.45));
            Color c = STYLE_COLORS[styleOf(v, Game3D.moveColor(move))];
            Path2D tip = new Path2D.Double();
            tip.moveTo(x2, y2);
            tip.lineTo(x2 - ux * head - uy * head * 0.55, y2 - uy * head + ux * head * 0.55);
            tip.lineTo(x2 - ux * head + uy * head * 0.55, y2 - uy * head - ux * head * 0.55);
            tip.closePath();
            Line2D shaft = new Line2D.Double(x1, y1, x2 - ux * head * 0.8, y2 - uy * head * 0.8);
            g.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(255, 255, 255, 210));
            g.draw(shaft);
            g.draw(tip);
            g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 230));
            g.draw(shaft);
            g.fill(tip);
        }

        // ---- piece rendering ----

        static Color shade(Color base, double light, float fade, Color bg) {
            double k = 0.38 + 0.72 * Math.max(0, light);
            int r = (int) Math.min(255, base.getRed() * k), gr = (int) Math.min(255, base.getGreen() * k), b = (int) Math.min(255, base.getBlue() * k);
            if (bg != null && fade > 0) {
                r = (int) (r + (bg.getRed() - r) * fade);
                gr = (int) (gr + (bg.getGreen() - gr) * fade);
                b = (int) (b + (bg.getBlue() - b) * fade);
            }
            return new Color(r, gr, b);
        }

        static double dot(double[] a, double[] b) {
            return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        }

        /**
         * Draws one piece centred at world (x, y, z): red cube, blue sphere, green spiky ball or yellow
         * tetrahedron. Faces are lit from the upper left and hidden faces are culled; fade mixes the colour
         * towards the background for depth cueing.
         */
        static void paintPiece(Graphics2D g0, Cam cam, int style, double x, double y, double z, float alpha, float fade, Color bg) {
            Graphics2D g = (Graphics2D) g0.create();
            if (alpha < 1f) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            Color base = STYLE_COLORS[style];
            Color edge = shade(base, -1, fade, bg).darker();
            double[] center = cam.toCam(x, y, z);
            double scale = cam.f / center[2];
            g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (style) {
                case STYLE_X:
                case STYLE_O:
                    paintBillboard(g, cam, style, center, scale, base, fade, bg);
                    break;
                case STYLE_CUBE: {
                    double s = 0.26;
                    double[][] v = new double[8][];
                    for (int i = 0; i < 8; i++) {
                        v[i] = cam.toCam(x + ((i & 1) == 0 ? -s : s), y + ((i & 2) == 0 ? -s : s), z + ((i & 4) == 0 ? -s : s));
                    }
                    int[][] faces = {{0, 2, 6, 4}, {1, 5, 7, 3}, {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 6, 7, 5}};
                    double[][] normals = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
                    for (int fi = 0; fi < 6; fi++) {
                        double[] n = cam.rot(normals[fi][0], normals[fi][1], normals[fi][2]);
                        double[] p = v[faces[fi][0]];
                        if (dot(n, p) >= 0) continue; // facing away
                        Path2D poly = new Path2D.Double();
                        for (int k = 0; k < 4; k++) {
                            double[] q = v[faces[fi][k]];
                            if (k == 0) poly.moveTo(cam.sx(q), cam.sy(q));
                            else poly.lineTo(cam.sx(q), cam.sy(q));
                        }
                        poly.closePath();
                        g.setColor(shade(base, dot(n, LIGHT), fade, bg));
                        g.fill(poly);
                        g.setColor(edge);
                        g.draw(poly);
                    }
                    break;
                }
                case STYLE_TETRA: {
                    // Regular tetrahedron standing on a flat triangular base with its point up, centred on the cell
                    double edgeLen = 0.66;
                    double height = edgeLen * Math.sqrt(2.0 / 3.0);
                    double baseR = edgeLen / Math.sqrt(3);
                    double baseY = y - height / 4;          // the centre of a tetrahedron is 1/4 of the way up
                    double[][] wv = new double[4][];        // world-space vertices: 3 base corners + apex
                    for (int i = 0; i < 3; i++) {
                        double a = Math.toRadians(90 + 120 * i);
                        wv[i] = new double[]{x + baseR * Math.cos(a), baseY, z + baseR * Math.sin(a)};
                    }
                    wv[3] = new double[]{x, baseY + height, z};
                    int[][] faceIdx = {{0, 1, 2}, {0, 1, 3}, {1, 2, 3}, {2, 0, 3}};
                    List<double[][]> faces = new ArrayList<>();
                    List<double[]> normals = new ArrayList<>();
                    double[] centre = {x, y, z};
                    for (int[] fv : faceIdx) {
                        double[] p0 = wv[fv[0]], p1 = wv[fv[1]], p2 = wv[fv[2]];
                        double[] u = {p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]};
                        double[] v = {p2[0] - p0[0], p2[1] - p0[1], p2[2] - p0[2]};
                        double[] nw = normalize(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]);
                        double[] out = {(p0[0] + p1[0] + p2[0]) / 3 - centre[0], (p0[1] + p1[1] + p2[1]) / 3 - centre[1],
                                (p0[2] + p1[2] + p2[2]) / 3 - centre[2]};
                        if (dot(nw, out) < 0) nw = new double[]{-nw[0], -nw[1], -nw[2]}; // make the normal point outwards
                        normals.add(nw);
                        faces.add(new double[][]{cam.toCam(p0[0], p0[1], p0[2]), cam.toCam(p1[0], p1[1], p1[2]),
                                cam.toCam(p2[0], p2[1], p2[2])});
                    }
                    for (int fi = 0; fi < faces.size(); fi++) {
                        double[] nw = normals.get(fi);
                        double[] n = cam.rot(nw[0], nw[1], nw[2]);
                        double[][] face = faces.get(fi);
                        if (dot(n, face[0]) >= 0) continue;
                        Path2D poly = new Path2D.Double();
                        for (int k = 0; k < face.length; k++) {
                            if (k == 0) poly.moveTo(cam.sx(face[k]), cam.sy(face[k]));
                            else poly.lineTo(cam.sx(face[k]), cam.sy(face[k]));
                        }
                        poly.closePath();
                        g.setColor(shade(base, dot(n, LIGHT), fade, bg));
                        g.fill(poly);
                        g.setColor(edge);
                        g.draw(poly);
                    }
                    break;
                }
                case STYLE_SPHERE: {
                    double r = 0.3 * scale;
                    double sx = cam.sx(center), sy = cam.sy(center);
                    Color light = shade(base, 1.25, fade, bg), dark = shade(base, -0.2, fade, bg);
                    g.setPaint(new RadialGradientPaint(new Point2D.Double(sx - r * 0.38, sy - r * 0.42), (float) (r * 1.35),
                            new float[]{0f, 0.25f, 1f}, new Color[]{brighter(light), light, dark}));
                    g.fill(new Ellipse2D.Double(sx - r, sy - r, 2 * r, 2 * r));
                    g.setColor(edge);
                    g.draw(new Ellipse2D.Double(sx - r, sy - r, 2 * r, 2 * r));
                    break;
                }
                default: { // STYLE_SPIKY: spiky ball
                    double core = 0.19, len = 0.38, baseHalf = 0.085;
                    double sx = cam.sx(center), sy = cam.sy(center);
                    List<double[]> back = new ArrayList<>(), front = new ArrayList<>();
                    for (double[] d : SPIKES) {
                        double[] dc = cam.rot(d[0], d[1], d[2]);
                        (dc[2] > 0 ? back : front).add(new double[]{d[0], d[1], d[2], dc[0], dc[1], dc[2]});
                    }
                    front.sort((a, b) -> Double.compare(b[5], a[5]));
                    back.sort((a, b) -> Double.compare(b[5], a[5]));
                    for (double[] s : back) spike(g, cam, x, y, z, s, core, len, baseHalf, base, edge, fade, bg);
                    double r = core * 1.05 * scale;
                    Color light = shade(base, 1.1, fade, bg), dark = shade(base, -0.3, fade, bg);
                    g.setPaint(new RadialGradientPaint(new Point2D.Double(sx - r * 0.35, sy - r * 0.4), (float) (r * 1.4),
                            new float[]{0f, 1f}, new Color[]{light, dark}));
                    g.fill(new Ellipse2D.Double(sx - r, sy - r, 2 * r, 2 * r));
                    for (double[] s : front) spike(g, cam, x, y, z, s, core, len, baseHalf, base, edge, fade, bg);
                }
            }
            g.dispose();
        }

        /**
         * X and O are drawn as symbols that always face the viewer (billboards), so they read the same from any
         * angle; their size still shrinks with distance like everything else.
         */
        static void paintBillboard(Graphics2D g, Cam cam, int style, double[] center, double scale, Color base, float fade, Color bg) {
            double sx = cam.sx(center), sy = cam.sy(center);
            Shape shape;
            if (style == STYLE_X) {
                double r = 0.25 * scale;
                Path2D x = new Path2D.Double();
                x.moveTo(sx - r, sy - r);
                x.lineTo(sx + r, sy + r);
                x.moveTo(sx - r, sy + r);
                x.lineTo(sx + r, sy - r);
                shape = x;
            } else {
                double r = 0.235 * scale;
                shape = new Ellipse2D.Double(sx - r, sy - r, 2 * r, 2 * r);
            }
            float w = (float) (0.12 * scale);
            Color main = shade(base, 0.75, fade, bg);
            Color dark = shade(base, -0.6, fade, bg);
            Color light = shade(base, 1.3, fade, bg);
            g.setStroke(new BasicStroke(w * 1.45f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(dark);
            g.draw(shape);
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(main);
            g.draw(shape);
            // a thin highlight towards the light (upper left) gives the symbol some depth
            Graphics2D h = (Graphics2D) g.create();
            h.translate(-w * 0.18, -w * 0.18);
            h.setStroke(new BasicStroke(w * 0.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            h.setColor(brighter(light));
            h.draw(shape);
            h.dispose();
        }

        /** The 3x3x3 centre brick: a solid block with mortar lines. */
        static void paintBrick(Graphics2D g0, Cam cam, double x, double y, double z, float alpha, float fade) {
            Graphics2D g = (Graphics2D) g0.create();
            if (alpha < 1f) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            double s = 0.42;
            // each face: 4 corners in world space, ordered so corner 0 -> 1 runs along a brick course
            // and corner 0 -> 3 runs across the courses
            double[][][] faces = {
                    {{-s, -s, -s}, {s, -s, -s}, {s, s, -s}, {-s, s, -s}},   // front  (z-)
                    {{s, -s, s}, {-s, -s, s}, {-s, s, s}, {s, s, s}},       // back   (z+)
                    {{-s, -s, s}, {-s, -s, -s}, {-s, s, -s}, {-s, s, s}},   // left   (x-)
                    {{s, -s, -s}, {s, -s, s}, {s, s, s}, {s, s, -s}},       // right  (x+)
                    {{-s, s, -s}, {s, s, -s}, {s, s, s}, {-s, s, s}},       // top    (y+)
                    {{-s, -s, s}, {s, -s, s}, {s, -s, -s}, {-s, -s, -s}},   // bottom (y-)
            };
            double[][] normals = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
            Color mortar = new Color(232, 222, 205);
            for (int fi = 0; fi < 6; fi++) {
                double[] n = cam.rot(normals[fi][0], normals[fi][1], normals[fi][2]);
                double[][] cw = new double[4][];
                for (int k = 0; k < 4; k++) cw[k] = new double[]{x + faces[fi][k][0], y + faces[fi][k][1], z + faces[fi][k][2]};
                double[] c0 = cam.toCam(cw[0][0], cw[0][1], cw[0][2]);
                if (dot(n, c0) >= 0) continue;
                Path2D poly = new Path2D.Double();
                for (int k = 0; k < 4; k++) {
                    double[] q = cam.toCam(cw[k][0], cw[k][1], cw[k][2]);
                    if (k == 0) poly.moveTo(cam.sx(q), cam.sy(q));
                    else poly.lineTo(cam.sx(q), cam.sy(q));
                }
                poly.closePath();
                double light = dot(n, LIGHT);
                g.setColor(shade(BRICK_COLOR, light, fade, VIEW_BG));
                g.fill(poly);
                // mortar: 3 courses, joints staggered from course to course
                g.setColor(shade(mortar, 0.4 + 0.6 * Math.max(0, light), fade, VIEW_BG));
                g.setStroke(new BasicStroke((float) Math.max(1, 0.025 * cam.f / c0[2]), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                for (int course = 1; course < 3; course++) {
                    double t = course / 3.0;
                    drawFaceLine(g, cam, cw, 0, t, 1, t);
                }
                for (int course = 0; course < 3; course++) {
                    double t0 = course / 3.0, t1 = (course + 1) / 3.0;
                    double[] joints = course % 2 == 0 ? new double[]{0.5} : new double[]{0.25, 0.75};
                    for (double u : joints) drawFaceLine(g, cam, cw, u, t0, u, t1);
                }
                g.setColor(shade(BRICK_COLOR, -0.8, fade, VIEW_BG));
                g.setStroke(new BasicStroke(1.2f));
                g.draw(poly);
            }
            g.dispose();
        }

        /** Line between two points given as (u along edge 0->1, t along edge 0->3) on a face; perspective-correct. */
        static void drawFaceLine(Graphics2D g, Cam cam, double[][] cw, double u0, double t0, double u1, double t1) {
            double[] a = facePoint(cw, u0, t0), b = facePoint(cw, u1, t1);
            double[] ca = cam.toCam(a[0], a[1], a[2]), cb = cam.toCam(b[0], b[1], b[2]);
            g.draw(new Line2D.Double(cam.sx(ca), cam.sy(ca), cam.sx(cb), cam.sy(cb)));
        }

        static double[] facePoint(double[][] cw, double u, double t) {
            double[] p = new double[3];
            for (int i = 0; i < 3; i++) p[i] = cw[0][i] + (cw[1][i] - cw[0][i]) * u + (cw[3][i] - cw[0][i]) * t;
            return p;
        }

        static Color brighter(Color c) {
            return new Color(Math.min(255, c.getRed() + 70), Math.min(255, c.getGreen() + 70), Math.min(255, c.getBlue() + 70));
        }

        /** 14 spike directions: 6 along the axes and 8 towards the corners. */
        static final double[][] SPIKES = buildSpikes();

        static double[][] buildSpikes() {
            List<double[]> list = new ArrayList<>();
            for (int a = 0; a < 3; a++) {
                for (int s = -1; s <= 1; s += 2) {
                    double[] d = new double[3];
                    d[a] = s;
                    list.add(d);
                }
            }
            double k = 1 / Math.sqrt(3);
            for (int i = 0; i < 8; i++) list.add(new double[]{(i & 1) == 0 ? -k : k, (i & 2) == 0 ? -k : k, (i & 4) == 0 ? -k : k});
            return list.toArray(new double[0][]);
        }

        static void spike(Graphics2D g, Cam cam, double x, double y, double z, double[] s, double core, double len,
                          double baseHalf, Color base, Color edge, float fade, Color bg) {
            double[] tip = cam.toCam(x + s[0] * len, y + s[1] * len, z + s[2] * len);
            double[] foot = cam.toCam(x + s[0] * core * 0.8, y + s[1] * core * 0.8, z + s[2] * core * 0.8);
            double tx = cam.sx(tip), ty = cam.sy(tip), fx = cam.sx(foot), fy = cam.sy(foot);
            double dx = tx - fx, dy = ty - fy, l = Math.hypot(dx, dy);
            double w = baseHalf * cam.f / foot[2];
            double px, py;
            if (l < 1e-6) {
                px = w;
                py = 0;
            } else {
                px = -dy / l * w;
                py = dx / l * w;
            }
            Path2D tri = new Path2D.Double();
            if (l < w * 0.6) { // spike pointing at the viewer: draw it as a small diamond
                tri.moveTo(fx - w, fy);
                tri.lineTo(fx, fy - w);
                tri.lineTo(fx + w, fy);
                tri.lineTo(fx, fy + w);
            } else {
                tri.moveTo(fx + px, fy + py);
                tri.lineTo(tx, ty);
                tri.lineTo(fx - px, fy - py);
            }
            tri.closePath();
            double[] n = new double[]{s[3], s[4], s[5]};
            g.setColor(shade(base, dot(n, LIGHT) * 0.8 + 0.15, fade, bg));
            g.fill(tri);
            g.setColor(edge);
            g.draw(tri);
        }
    }

    // =====================================================================
    // The flat board view (7x7)
    // =====================================================================

    static class View2D extends BoardView {
        static final Color LIGHT_SQ = new Color(238, 231, 216);
        static final Color DARK_SQ = new Color(218, 205, 180);
        static final Color FRAME = new Color(122, 100, 72);

        private Point pressPoint, dragPoint;
        private boolean dragging, deselectOnRelease;
        private int pressCell = -1;

        View2D() {
            setBackground(VIEW_BG);
            setPreferredSize(new Dimension(600, 600));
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
                    int c = cellAt(e.getPoint());
                    boolean active = c != -1 && pos != null && controller != null
                            && ((pos.colorAt(c) >= 0 && controller.canPick(c)) || targets.contains(c));
                    setCursor(Cursor.getPredefinedCursor(active ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        @Override
        void clearSelection() {
            pressCell = -1;
            dragging = false;
            dragPoint = null;
            super.clearSelection();
        }

        // ---- geometry: row n at the top, row 1 at the bottom, column A on the left ----
        private static final int MARGIN = 26;

        int cellSize() {
            int size = Math.min(getWidth() - MARGIN - 30, getHeight() - MARGIN - 30);
            return Math.max(16, size / v.n);
        }

        int originX() {
            return MARGIN + (getWidth() - MARGIN - v.n * cellSize()) / 2;
        }

        int originY() {
            return (getHeight() - MARGIN - v.n * cellSize()) / 2;
        }

        int cellAt(Point p) {
            int cs = cellSize();
            int x = p.x - originX(), y = p.y - originY();
            if (x < 0 || y < 0 || x >= v.n * cs || y >= v.n * cs) return -1;
            return v.cell(x / cs, v.n - 1 - y / cs, 0);
        }

        Rectangle cellRect(int cell) {
            int cs = cellSize();
            return new Rectangle(originX() + v.cx(cell) * cs, originY() + (v.n - 1 - v.cy(cell)) * cs, cs, cs);
        }

        // ---- mouse: drag a piece, or click it and then a highlighted square ----
        private void press(MouseEvent e) {
            if (controller == null || pos == null || !SwingUtilities.isLeftMouseButton(e)) return;
            int c = cellAt(e.getPoint());
            if (selected != -1 && targets.contains(c)) {
                int from = selected;
                clearSelection();
                controller.moved(from, c);
                return;
            }
            if (c != -1 && pos.colorAt(c) >= 0 && controller.canPick(c)) {
                deselectOnRelease = c == selected;
                select(c);
                pressCell = c;
                pressPoint = e.getPoint();
                dragging = false;
            } else {
                clearSelection();
            }
        }

        private void drag(MouseEvent e) {
            if (pressCell == -1) return;
            if (!dragging && pressPoint.distance(e.getPoint()) > 4) dragging = true;
            dragPoint = e.getPoint();
            hoverCell = cellAt(e.getPoint());
            repaint();
        }

        private void release(MouseEvent e) {
            if (pressCell == -1) return;
            int from = pressCell;
            pressCell = -1;
            if (dragging) {
                dragging = false;
                dragPoint = null;
                int c = cellAt(e.getPoint());
                if (targets.contains(c)) {
                    clearSelection();
                    controller.moved(from, c);
                    return;
                }
                // dropped somewhere illegal: the piece snaps back and stays selected
            } else if (deselectOnRelease) {
                clearSelection();
                return;
            }
            repaint();
        }

        // ---- painting ----
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g.setPaint(new GradientPaint(0, 0, new Color(250, 251, 253), 0, h, new Color(226, 229, 236)));
            g.fillRect(0, 0, w, h);
            if (pos == null) return;
            int cs = cellSize(), ox = originX(), oy = originY(), size = v.n * cs;

            g.setColor(new Color(0, 0, 0, 35));
            g.fillRoundRect(ox - 7 + 4, oy - 7 + 4, size + 14, size + 14, 16, 16);
            g.setColor(FRAME);
            g.fillRoundRect(ox - 7, oy - 7, size + 14, size + 14, 16, 16);

            long win = pos.completedLines();
            int lastFrom = lastMove == -1 ? -1 : Game3D.moveFrom(lastMove), lastTo = lastMove == -1 ? -1 : Game3D.moveTo(lastMove);
            for (int c = 0; c < v.cells; c++) {
                Rectangle r = cellRect(c);
                g.setColor((v.cx(c) + v.cy(c)) % 2 == 0 ? DARK_SQ : LIGHT_SQ);
                g.fillRect(r.x, r.y, r.width, r.height);
                if (c == lastFrom || c == lastTo) fill(g, r, new Color(255, 214, 10, 95));
                if ((win >>> c & 1) != 0) fill(g, r, new Color(40, 170, 80, 120));
            }

            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(new Color(90, 80, 65));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < v.n; i++) {
                String rank = String.valueOf(v.n - i);
                g.drawString(rank, ox - 14 - fm.stringWidth(rank), oy + i * cs + cs / 2 + fm.getAscent() / 2 - 2);
                String file = String.valueOf((char) ('A' + i));
                g.drawString(file, ox + i * cs + cs / 2 - fm.stringWidth(file) / 2, oy + size + 12 + fm.getAscent());
            }

            if (selected != -1) fill(g, cellRect(selected), new Color(255, 190, 0, 110));
            for (int t : targets) {
                Rectangle r = cellRect(t);
                if (dragging && hoverCell == t) {
                    fill(g, r, new Color(40, 150, 70, 90));
                } else {
                    g.setColor(new Color(40, 120, 60, 160));
                    int d = (int) (cs * 0.28);
                    g.fillOval(r.x + (cs - d) / 2, r.y + (cs - d) / 2, d, d);
                }
            }
            for (int c = 0; c < v.cells; c++) {
                int col = pos.colorAt(c);
                if (col < 0) continue;
                Rectangle r = cellRect(c);
                drawPiece(g, styleOf(v, col), r.getCenterX(), r.getCenterY(), cs, dragging && c == selected ? 0.25f : 1f);
            }
            if (arrowMove != -1) {
                Rectangle a = cellRect(Game3D.moveFrom(arrowMove)), b = cellRect(Game3D.moveTo(arrowMove));
                drawArrow(g, a.getCenterX(), a.getCenterY(), b.getCenterX(), b.getCenterY(),
                        STYLE_COLORS[styleOf(v, Game3D.moveColor(arrowMove))], cs);
            }
            if (dragging && dragPoint != null && selected != -1) {
                drawPiece(g, styleOf(v, pos.colorAt(selected)), dragPoint.x, dragPoint.y, cs * 1.1, 0.95f);
            }
            g.dispose();
        }

        private static void fill(Graphics2D g, Rectangle r, Color c) {
            g.setColor(c);
            g.fillRect(r.x, r.y, r.width, r.height);
        }

        /** X as a red cross, O as a blue ring, like the 4x4 board. */
        static void drawPiece(Graphics2D g0, int style, double cx, double cy, double size, float alpha) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            g.setStroke(new BasicStroke((float) (size * 0.13), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int pass = 0; pass < 2; pass++) {
                double dx = pass == 0 ? Math.max(1.5, size * 0.025) : 0;
                g.setColor(pass == 0 ? new Color(0, 0, 0, 45) : STYLE_COLORS[style]);
                if (style == STYLE_X) {
                    double d = size * 0.25;
                    g.draw(new Line2D.Double(cx - d + dx, cy - d + dx, cx + d + dx, cy + d + dx));
                    g.draw(new Line2D.Double(cx - d + dx, cy + d + dx, cx + d + dx, cy - d + dx));
                } else {
                    double r = size * 0.27;
                    g.draw(new Ellipse2D.Double(cx - r + dx, cy - r + dx, 2 * r, 2 * r));
                }
            }
            g.dispose();
        }

        static void drawArrow(Graphics2D g, double x1, double y1, double x2, double y2, Color c, int cs) {
            double len = Math.hypot(x2 - x1, y2 - y1);
            if (len < 1) return;
            double ux = (x2 - x1) / len, uy = (y2 - y1) / len;
            double head = cs * 0.3;
            Path2D tip = new Path2D.Double();
            tip.moveTo(x2, y2);
            tip.lineTo(x2 - ux * head - uy * head * 0.55, y2 - uy * head + ux * head * 0.55);
            tip.lineTo(x2 - ux * head + uy * head * 0.55, y2 - uy * head - ux * head * 0.55);
            tip.closePath();
            Line2D shaft = new Line2D.Double(x1, y1, x2 - ux * head * 0.8, y2 - uy * head * 0.8);
            g.setStroke(new BasicStroke((float) (cs * 0.13), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(255, 255, 255, 210));
            g.draw(shaft);
            g.draw(tip);
            g.setStroke(new BasicStroke((float) (cs * 0.08), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 230));
            g.draw(shaft);
            g.fill(tip);
        }
    }
}
