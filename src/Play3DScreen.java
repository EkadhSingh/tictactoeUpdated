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
 * Play screen for the 7x7 game (Game3D.GRID7): a flat board, two players or against the computer, and an analysis
 * panel (from Game3D.Solver) that can be shown or hidden. (The name is left over from the removed 3D cube games.)
 *
 * Click one of your pieces and then a highlighted cell, or drag the piece onto it.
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
        view = new View2D();
        computerThread = Executors.newSingleThreadExecutor(daemon(variant.name + " computer"));
        analysisThread = Executors.newSingleThreadExecutor(daemon(variant.name + " analysis"));
        int n = variant.n;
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
            return variant.playerNames[p.turn] + " has no legal moves \u2014 it's a draw.";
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

    /** Small picture of a piece, drawn like the board's pieces. */
    static Icon pieceIcon(int style, int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        View2D.drawPiece(g, style, size / 2.0, size / 2.0, size, 1f);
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
        Game3D.Variant v = Game3D.GRID7;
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
