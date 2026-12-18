import javax.swing.*;
import java.util.*;

public class ExportTest {
    static int fails = 0;
    static void check(boolean ok, String w) { System.out.println((ok ? "ok: " : "FAIL: ") + w); if (!ok) fails++; }
    static void ui(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

    static String tree(GameGUI.AnalyzerScreen an, GameGUI.AnalyzerScreen.Node n) {
        StringBuilder sb = new StringBuilder(an.rules.sq(Math.max(n.from, 1)) + "-" + an.rules.sq(Math.max(n.to, 1)) + (n == an.current ? "*" : "") + "[");
        List<String> kids = new ArrayList<>();
        for (GameGUI.AnalyzerScreen.Node c : n.children) kids.add(tree(an, c));
        Collections.sort(kids);
        return sb.append(String.join(",", kids)).append("]").toString();
    }

    static void puzzleRoundTrip(GameGUI.PuzzleScreen ps, String label, int look) throws Exception {
        ui(() -> { ps.lookBox.setSelectedIndex(look); ps.lengthBox.setSelectedIndex(Math.min(2, ps.lengthBox.getItemCount() - 1)); });
        long start = ps.startBoard;
        // one wrong try, then the right move, then the reply
        GameGUI.MoveEval best = ps.v.optimalWinningMoves(ps.current).get(0);
        GameGUI.MoveEval wrong = null;
        for (GameGUI.MoveEval e : ps.v.evaluateMoves(ps.current)) if (e.kind != 1 || ps.rules.distance(e.next) != ps.rules.distance(ps.current) - 1) { wrong = e; break; }
        final GameGUI.MoveEval w = wrong;
        if (w != null) ui(() -> ps.attempt(w.from, w.to));
        ui(() -> ps.attempt(best.from, best.to));
        for (int i = 0; i < 60 && ps.waiting; i++) Thread.sleep(50);
        List<Long> line = new ArrayList<>(ps.line);
        List<String> wrongs = new ArrayList<>();
        for (int[] x : ps.wrongTries) wrongs.add(Arrays.toString(x));
        String text = ps.exportText(true);
        if (label.equals("5x5")) System.out.println("---- example puzzle export ----\n" + text + "-------------------------------");
        ui(() -> ps.newPuzzle());
        ui(() -> ps.importDoc(Exports.parse(text)));
        List<String> wrongs2 = new ArrayList<>();
        for (int[] x : ps.wrongTries) wrongs2.add(Arrays.toString(x));
        check(ps.startBoard == start && ps.line.equals(line) && wrongs2.equals(wrongs) && ps.mistakes == wrongs.size(),
              label + " puzzle (shown as " + ps.lookBox.getSelectedItem() + "): whole history comes back (" + (line.size() - 1) + " moves, " + wrongs.size() + " wrong tries)");
        String startOnly = ps.exportText(false);
        ui(() -> ps.importDoc(Exports.parse(startOnly)));
        check(ps.startBoard == start && ps.line.size() == 1, label + " puzzle: start only comes back as the start");
    }

    static void analyzerRoundTrip(GameGUI.AnalyzerScreen an, String label) throws Exception {
        Rules r = an.rules;
        // a position placed with the side to move against the parity (so it's stored swapped)
        long p0 = r.puzzle(r.puzzleLengths()[Math.min(2, r.puzzleLengths().length - 1)], 0);
        ui(() -> { an.sideBox.setSelectedIndex(1 - r.turn(p0)); an.setPlaced(p0); });
        check(an.swapBox.isSelected(), label + " analyzer: set up with the other side to move (stored swapped)");
        // a tree: main line of 3 moves, an alternative at move 2, and one at move 1
        ui(() -> { an.playBest(); an.playBest(); an.playBest(); an.back(); an.back(); });
        long alt = -1;
        for (GameGUI.MoveEval e : an.v.evaluateMoves(an.current.board)) if (e.next != an.current.lastChild.board) { alt = e.next; break; }
        final long a2 = alt;
        ui(() -> { an.playMove(a2); an.playBest(); an.first(); });
        long alt1 = -1;
        for (GameGUI.MoveEval e : an.v.evaluateMoves(an.root.board)) if (e.next != an.root.lastChild.board) { alt1 = e.next; break; }
        final long a1 = alt1;
        ui(() -> { an.playMove(a1); an.back(); an.forward(); an.forward(); });
        String before = tree(an, an.root);
        long rootBoard = an.root.board;
        boolean sw = an.swapBox.isSelected();
        String text = an.exportText(true);
        if (label.equals("5x5")) System.out.println("---- example analyzer export ----\n" + text + "---------------------------------");
        ui(() -> an.setRoot(r.puzzle(r.puzzleLengths()[0], 0)));
        ui(() -> an.importDoc(Exports.parse(text)));
        check(an.root.board == rootBoard && an.swapBox.isSelected() == sw && tree(an, an.root).equals(before),
              label + " analyzer: whole move tree, branches and the position on screen come back");
        String startOnly = an.exportText(false);
        ui(() -> an.importDoc(Exports.parse(startOnly)));
        check(an.root.board == rootBoard && an.root.children.isEmpty() && an.current == an.root, label + " analyzer: start only comes back as the start");
    }

    public static void main(String[] a) throws Exception {
        Boards b = new Boards();
        GameGUI[] g = new GameGUI[1];
        SwingUtilities.invokeAndWait(() -> g[0] = new GameGUI(b));
        GameGUI gui = g[0];
        check(gui.five != null, "the 5x5 file loads at startup");
        puzzleRoundTrip(gui.puzzleScreen, "4x4", 0);
        puzzleRoundTrip(gui.puzzleScreen, "4x4", 2);
        puzzleRoundTrip(gui.puzzle5Screen, "5x5", 1);
        analyzerRoundTrip(gui.analyzerScreen, "4x4");
        analyzerRoundTrip(gui.analyzer5Screen, "5x5");
        // Play
        GameGUI.PlayScreen pl = gui.playScreen;
        ui(() -> { pl.newGame(); for (int i = 0; i < 5; i++) pl.playMove(gui.bestMove(pl.current(), false)); pl.undo(); });
        List<Integer> hist = new ArrayList<>(pl.history);
        int idx = pl.index;
        String gtext = pl.exportText();
        ui(() -> pl.newGame());
        ui(() -> pl.importDoc(Exports.parse(gtext)));
        check(pl.history.equals(hist) && pl.index == idx, "4x4 game: every move and the position on screen come back (" + (hist.size() - 1) + " moves, on move " + idx + ")");
        // Import routing from a duel-style minigame text
        long p3 = gui.five.puzzle(3, 0);                  // short 5x5 puzzles are sampled: take one and keep it
        String mini = Exports.header("duel minigame", 5) + "Players: A (host) and B\n" + "Attacker: A (X), win in 3 moves\n"
            + Exports.position(gui.five, p3, gui.five.turn(p3)) + "Saved: whole history\n";
        ui(() -> gui.openDoc(gui, Exports.parse(mini)));
        check(gui.analyzer5Screen.root.board == p3 || gui.analyzer5Screen.root.board == gui.five.swapColors(p3),
              "a duel minigame file opens in the 5x5 Analyzer");
        // Bad files
        for (String bad : new String[]{"hello", Exports.MAGIC + "\nType: puzzle\nBoard: 4x4\nPieces: X: A1 A2 A3 A4   O: B1 B2 B3\nTo move: X\n",
                                       Exports.MAGIC + "\nType: analyzer\nBoard: 4x4\n" + Exports.position(gui.four, gui.four.start(), 0) + "Moves:\n1. X A1-D4\n"}) {
            boolean refused = false;
            try { Exports.Doc d = Exports.parse(bad); gui.analyzerScreen.importDoc(d); } catch (IllegalArgumentException | IllegalStateException e) { refused = true; System.out.println("   refused: " + e.getMessage()); }
            check(refused, "a bad file is refused with a message");
        }
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
        System.exit(0);
    }
}
