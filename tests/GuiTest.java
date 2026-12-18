import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

public class GuiTest {
    static int fails = 0;
    static void check(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL: " + what); } else System.out.println("ok: " + what); }

    static void shot(Component c, String file, int w, int h) throws Exception {
        c.setSize(w, h);
        layout(c);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.printAll(g);
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", new File(file));
    }
    static void layout(Component c) { c.doLayout(); if (c instanceof Container) for (Component k : ((Container) c).getComponents()) layout(k); }

    /** Plays a puzzle screen's puzzle to the end with the best moves, waiting for the computer's replies. */
    static void solve(GameGUI.PuzzleScreen ps) throws Exception {
        for (int guard = 0; guard < 40 && !ps.solved; guard++) {
            final long cur = ps.current;
            GameGUI.MoveEval best = ps.v.optimalWinningMoves(cur).get(0);
            SwingUtilities.invokeAndWait(() -> ps.attempt(best.from, best.to));
            for (int i = 0; i < 50 && ps.waiting; i++) Thread.sleep(50);
        }
    }

    static void runScreens(GameGUI gui, GameGUI.View v, String label) throws Exception {
        Rules r = v.r;
        GameGUI.PuzzleScreen[] psh = new GameGUI.PuzzleScreen[1];
        GameGUI.AnalyzerScreen[] ash = new GameGUI.AnalyzerScreen[1];
        SwingUtilities.invokeAndWait(() -> {
            psh[0] = gui.new PuzzleScreen(v, "Puzzles", "test");
            ash[0] = gui.new AnalyzerScreen(v, "Analyzer", "test");
            psh[0].analyzer = ash[0];
            ash[0].puzzles = psh[0];
        });
        GameGUI.PuzzleScreen ps = psh[0];
        GameGUI.AnalyzerScreen an = ash[0];

        // A puzzle of each length: it is a real win in that many moves, and playing the best moves solves it
        for (int len : r.puzzleLengths()) {
            if (len > 6) break;
            int idx = ps.lengths.indexOf(len);
            SwingUtilities.invokeAndWait(() -> ps.lengthBox.setSelectedIndex(idx));   // fires newPuzzle
            long start = ps.startBoard;
            check(r.result(start) == r.turn(start) + 1 && r.distance(start) == 2 * len - 1, label + " puzzle is a win in " + len);
            solve(ps);
            check(ps.solved && ps.mistakes == 0, label + " win-in-" + len + " puzzle solved with best moves");
            check(ps.line.size() == 2 * len, label + " puzzle line has all " + (2 * len - 1) + " moves (" + (ps.line.size() - 1) + ")");
        }
        // Previous / Next
        int hist = ps.history.size();
        long last = ps.startBoard;
        SwingUtilities.invokeAndWait(ps::previousPuzzle);
        check(ps.startBoard != last || hist == 1, label + " Previous puzzle goes back");
        check(ps.nextButton.isEnabled(), label + " Next enabled after going back");
        SwingUtilities.invokeAndWait(ps::nextPuzzle);
        check(ps.startBoard == last && !ps.nextButton.isEnabled(), label + " Next returns to the latest, then disabled");
        // Hidden random length
        SwingUtilities.invokeAndWait(() -> ps.randomBox.doClick());
        check(ps.hidden && ps.titleLabel.getText().contains("length hidden") && !ps.infoLabel.getText().matches(".*in \\d+ move.*"),
                label + " random-length puzzle hides its length");
        SwingUtilities.invokeAndWait(() -> ps.randomBox.doClick());
        // Open in Analyzer keeps the moves: play two moves of a puzzle first
        SwingUtilities.invokeAndWait(() -> ps.lengthBox.setSelectedIndex(ps.lengths.indexOf(r.puzzleLengths()[r.puzzleLengths().length > 2 ? 2 : 0])));
        GameGUI.MoveEval m1 = v.optimalWinningMoves(ps.current).get(0);
        SwingUtilities.invokeAndWait(() -> ps.attempt(m1.from, m1.to));
        for (int i = 0; i < 50 && ps.waiting; i++) Thread.sleep(50);
        SwingUtilities.invokeAndWait(ps::openInAnalyzer);
        check(an.current.depth() == ps.line.size() - 1 && an.root.board == ps.startBoard && an.current.board == ps.current,
                label + " Analyzer opens at the current position with the moves back to the puzzle start");

        // Placing pieces by hand, with the side to move NOT matching the parity
        SwingUtilities.invokeAndWait(() -> an.clearPlacement());
        int[] xs, os;
        if (r.n == 4) { xs = new int[]{1, 6, 11, 16}; os = new int[]{4, 7, 10, 13}; }   // both diagonals...
        else { xs = new int[]{1, 2, 7, 13, 19, 25}; os = new int[]{5, 9, 17, 21, 4, 22}; }
        // first make a harmless position: shift so no lines
        if (r.n == 4) { xs = new int[]{1, 2, 7, 12}; os = new int[]{3, 5, 14, 16}; }
        final int[] fx = xs, fo = os;
        for (int q : fx) SwingUtilities.invokeAndWait(() -> an.placeClick(q));
        for (int q : fo) SwingUtilities.invokeAndWait(() -> an.placeClick(q));   // X is full, so an empty square gets an O
        int[] all = new int[2 * r.p];
        System.arraycopy(fx, 0, all, 0, r.p);
        System.arraycopy(fo, 0, all, r.p, r.p);
        long shown = r.fromPieces(all);
        check(an.placeX.size() == r.p && an.placeO.size() == r.p, label + " placed " + r.p + " X and " + r.p + " O (" + an.placeX + " / " + an.placeO + ")");
        int parityTurn = r.turn(shown);
        int other = 1 - parityTurn;
        SwingUtilities.invokeAndWait(() -> an.sideBox.setSelectedIndex(other));
        check(an.swapBox.isSelected() && an.current.board == r.swapColors(shown),
                label + " side to move against the parity: stored with X and O swapped, shown swapped back");
        check(an.displayed(an.current.board) == shown, label + " the board shows the pieces exactly as placed");
        // the analysis equals the true value of 'shown' with 'other' to move = value of the swapped position
        check(an.evalLabel.getText().contains(v.resultText(r.swapColors(shown), true).split(" ")[0]),
                label + " analysis shown for the chosen side to move: " + an.evalLabel.getText().replaceAll("<[^>]+>", ""));
        SwingUtilities.invokeAndWait(() -> an.sideBox.setSelectedIndex(parityTurn));
        check(!an.swapBox.isSelected() && an.current.board == shown, label + " side to move matching the parity: stored as placed");
        SwingUtilities.invokeAndWait(() -> { an.placeButton.setSelected(false); an.setPlacing(false); });

        // Impossible: the side to move already has three in a row
        int[] imp = r.n == 4 ? new int[]{1, 2, 3, 16, 5, 7, 12, 14} : new int[]{1, 2, 3, 20, 24, 25, 6, 8, 10, 14, 16, 22};
        long ip = r.fromPieces(imp);
        int xTurnSide = 0;  // X has the line; make X the side to move
        SwingUtilities.invokeAndWait(() -> { an.sideBox.setSelectedIndex(xTurnSide); an.setPlaced(ip); });
        check(an.turnLabel.getText().contains("Impossible") && an.evalLabel.getText().contains("impossible"),
                label + " impossible position noted: " + an.evalLabel.getText().replaceAll("<[^>]+>", ""));
        SwingUtilities.invokeAndWait(() -> { an.sideBox.setSelectedIndex(1); });
        check(!an.turnLabel.getText().contains("Impossible") && an.evalLabel.getText().contains("wins"),
                label + " same pieces with O to move: X has already won");

        // Practice as puzzle from the analyzer
        SwingUtilities.invokeAndWait(() -> { an.swapBox.setSelected(false); an.setRoot(r.puzzle(r.puzzleLengths()[0], 0)); an.practiceAsPuzzle(); });
        check(ps.custom && ps.startBoard == an.current.board, label + " Practice as puzzle loads it in the puzzle screen");

        shot(ps, "/tmp/gt/" + label + "-puzzles.png", 1100, 700);
        SwingUtilities.invokeAndWait(() -> { an.clearPlacement(); an.placeClick(1); an.placeClick(7); });
        shot(an, "/tmp/gt/" + label + "-analyzer-placing.png", 1100, 700);
    }

    public static void main(String[] a) throws Exception {
        Boards b = new Boards();
        GameGUI[] g = new GameGUI[1];
        SwingUtilities.invokeAndWait(() -> g[0] = new GameGUI(b));
        GameGUI gui = g[0];
        runScreens(gui, gui.v4, "4x4");
        // The same screens through the 5x5 table-reader code, on the 4x4 table written by the C solver
        Rules.Five t44 = new Rules.Five(4, 4, 1, new File(a[0]), null);   // the compact 4x4 file from solve.c
        runScreens(gui, gui.new View(t44), "reader4x4");
        // 5x5 drawing (pieces only; no table here)
        Rules.Five five = new Rules.Five(5, 6, 2, null, null);
        GameGUI.BoardPanel[] bp = new GameGUI.BoardPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            bp[0] = gui.new BoardPanel();
            bp[0].view = gui.new View(five);
            bp[0].setBoard(five.fromPieces(new int[]{1, 2, 7, 13, 19, 24, 5, 9, 17, 21, 4, 22}));
            bp[0].arrow = new int[]{13, 18};
            bp[0].lastMove = new int[]{8, 7};
        });
        shot(bp[0], "/tmp/gt/5x5-board.png", 560, 560);
        // 7x7 and the duel's advanced settings
        SwingUtilities.invokeAndWait(() -> gui.showScreen("7x7"));
        shot(gui.play7x7Screen, "/tmp/gt/7x7.png", 1100, 700);
        SwingUtilities.invokeAndWait(() -> { gui.showScreen("Duel"); gui.duelScreen.playRobot(); gui.duelScreen.openAdvanced(); });
        shot(gui.duelScreen, "/tmp/gt/duel-advanced.png", 1100, 820);
        // Home screen
        SwingUtilities.invokeAndWait(() -> gui.showScreen("Home"));
        Component home = null;
        for (Component c : ((JPanel) gui.getContentPane().getComponent(0)).getComponents()) if (c.isVisible()) home = c;
        shot(home, "/tmp/gt/home.png", 1100, 740);
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
        System.exit(0);
    }
}
