import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/** The Puzzles screens' "Skip puzzles with only one safe first move" box, on 4x4 and 5x5, at every length. */
public class SkipForcedCheck {
    static int fails;
    static void check(boolean c, String what) { System.out.println((c ? "ok: " : "FAIL: ") + what); if (!c) fails++; }
    public static void main(String[] a) throws Exception {
        GameGUI[] g = new GameGUI[1];
        SwingUtilities.invokeAndWait(() -> g[0] = new GameGUI(new Boards()));
        GameGUI gui = g[0];
        for (GameGUI.PuzzleScreen ps : new GameGUI.PuzzleScreen[]{gui.puzzleScreen, gui.puzzle5Screen}) {
            if (ps == null) { check(false, "5x5 Puzzles screen missing (is the 5x5 file here?)"); continue; }
            String name = ps.rules.n + "x" + ps.rules.n;
            int[] stats = new int[3];                       // puzzles, bad with the box on, forced seen with it off
            SwingUtilities.invokeAndWait(() -> {
                ps.skipForcedBox.setSelected(true);
                for (int i = 0; i < ps.lengthBox.getItemCount(); i++) {
                    ps.lengthBox.setSelectedIndex(i);       // makes a new puzzle
                    for (int t = 0; t < 15; t++) {
                        ps.newPuzzle();
                        stats[0]++;
                        if (ps.rules.safeFirstMoves(ps.startBoard) < 2) stats[1]++;
                    }
                }
                ps.skipForcedBox.setSelected(false);
                ps.lengthBox.setSelectedIndex(Math.min(3, ps.lengthBox.getItemCount() - 1));
                for (int t = 0; t < 100; t++) {
                    ps.newPuzzle();
                    if (ps.rules.safeFirstMoves(ps.startBoard) == 1) stats[2]++;
                }
            });
            check(stats[1] == 0, name + ": with the box on, " + stats[0] + " puzzles over every length, " + stats[1] + " with only one safe first move");
            check(stats[2] > 0, name + ": with it off, such puzzles do come up (" + stats[2] + " of 100)");
        }
        SwingUtilities.invokeAndWait(() -> gui.showScreen("Puzzles"));
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {
            try {
                JComponent c = gui.puzzleScreen;
                c.setSize(1100, 820); inval(c); c.validate(); lay(c);
                BufferedImage img = new BufferedImage(1100, 820, BufferedImage.TYPE_INT_RGB);
                Graphics2D gr = img.createGraphics(); c.printAll(gr); gr.dispose();
                javax.imageio.ImageIO.write(img, "png", new java.io.File("/tmp/gt/puzzles-skip.png"));
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
        System.exit(0);
    }
    static void inval(Component c) { c.invalidate(); if (c instanceof Container) for (Component k : ((Container) c).getComponents()) inval(k); }
    static void lay(Component c) { c.doLayout(); if (c instanceof Container) for (Component k : ((Container) c).getComponents()) lay(k); }
}
