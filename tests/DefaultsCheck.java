import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

public class DefaultsCheck {
    static boolean ok = true;
    static void check(boolean c, String what) { System.out.println((c ? "ok: " : "FAIL: ") + what); ok &= c; }

    static DuelDefaults.Preset sample() {
        DuelDefaults.Preset p = new DuelDefaults.Preset();
        p.name = "Blitz & friends";
        p.myBase = 45; p.myInc = 2; p.oppBase = 20; p.oppInc = 1;
        p.myPen = 1; p.oppPen = 3;
        p.list = "1, 2, #3"; p.points = "1, 2, 4";
        p.gapMode = Duel.GAP_BOTH_NEXT; p.gapSec = 7; p.endMode = 3; p.look = DuelDefaults.LOOK_ME_O;
        p.atkBonus = 10; p.atkInc = 3; p.defBonus = 15; p.defInc = 4; p.engine = false; p.playAll = true; p.noForced = true;
        return p;
    }

    public static void main(String[] a) throws Exception {
        File f = new File("/tmp/gt/defaults-test.txt");
        f.delete();
        System.setProperty("threeinarow.defaults", f.getPath());
        Boards b = new Boards();
        Rules four = new Rules.Four(b);

        // 1. the file
        DuelDefaults.Preset p = sample();
        DuelDefaults.save(Arrays.asList(p, new DuelDefaults.Preset() {{ name = "Plain"; }}));
        List<DuelDefaults.Preset> back = DuelDefaults.load();
        check(back.size() == 2 && DuelDefaults.format(back).equals(DuelDefaults.format(Arrays.asList(p, back.get(1)))), "the file reads back exactly");

        // 2. loading from either seat, as "me" / "opponent"
        for (int me = 0; me < 2; me++) {
            Duel.Match m = new Duel.Match(four, null, "Host", new Random(1));
            m.guestJoined("Guest");
            m.handle(1 - me, new String[]{"AGREE", "1"}, 0);
            check(m.s.agreed[1 - me], "seat " + me + ": the other player had agreed");
            String err = m.handle(me, new String[]{"LOAD", p.name, p.toWire(me)}, 0);
            Duel.State s = m.s;
            int op = 1 - me;
            check(err == null, "seat " + me + ": the default loads");
            check(s.baseSec[me] == 45 && s.incSec[me] == 2 && s.baseSec[op] == 20 && s.incSec[op] == 1, "seat " + me + ": your time goes to you, the opponent's to them");
            check(s.penalty[me] == 1 && s.penalty[op] == 3, "seat " + me + ": penalties follow the players");
            check(s.fixedSymbol(me) == 1 && s.look != Duel.LOOK_DRAWN, "seat " + me + ": \"you always O\" shows this player as O");
            check(s.list.equals("1, 2, #3") && s.points.equals("1, 2, 4") && s.gapMode == Duel.GAP_BOTH_NEXT && s.gapSec == 7
                    && s.toEnd && s.noLimit && s.atkBonus == 10 && s.atkInc == 3 && s.defBonus == 15 && s.defInc == 4 && !s.defEngine && s.playAll && s.noForced,
                    "seat " + me + ": every shared setting is set");
            check(!s.agreed[0] && !s.agreed[1], "seat " + me + ": agreement is reset");
            check(s.message.contains("loaded their default") && s.message.contains(p.name), "seat " + me + ": message \"" + s.message + "\"");
            Duel.State c = Duel.State.decode(s.encode());
            check(DuelDefaults.format(Collections.singletonList(named(DuelDefaults.Preset.fromState(c, me), p.name)))
                    .equals(DuelDefaults.format(Collections.singletonList(p))), "seat " + me + ": saving the lobby's settings gives the same default back");
        }

        // 3. loading an unchanged default still resets agreement; a bad default changes nothing
        Duel.Match m = new Duel.Match(four, null, "Host", new Random(1));
        m.guestJoined("Guest");
        DuelDefaults.Preset plain = new DuelDefaults.Preset();
        m.handle(1, new String[]{"AGREE", "1"}, 0);
        m.handle(0, new String[]{"LOAD", "Plain", plain.toWire(0)}, 0);
        check(!m.s.agreed[1], "a default equal to the current settings still resets agreement");
        String before = m.s.encode();
        DuelDefaults.Preset bad = sample();
        bad.list = "1, 99";
        String err = m.handle(0, new String[]{"LOAD", "Bad", bad.toWire(0)}, 0);
        check(err != null && m.s.encode().equals(before), "a bad default is refused and nothing changes (" + err + ")");

        // 4. the screens, in a robot lobby
        f.delete();
        GameGUI[] g = new GameGUI[1];
        SwingUtilities.invokeAndWait(() -> g[0] = new GameGUI(b));
        GameGUI gui = g[0];
        DuelScreen d = gui.duelScreen;
        JFrame frame = new JFrame();
        SwingUtilities.invokeAndWait(() -> { gui.showScreen("Duel"); d.openDefaults(); });
        shot(d, "start-empty");
        check(!d.saveLobbyDefaultButton.isVisible(), "from the start screen: no 'save this lobby' button");
        SwingUtilities.invokeAndWait(() -> {
            d.newDefault();
            d.edName.setText("Quick");
            d.edMyBase.setValue(60);
            d.edOppBase.setValue(25);
            d.edList.setText("1, 2, 2");
            d.edLook.setSelectedIndex(DuelDefaults.LOOK_ME_X);
            d.saveEditedDefault();
        });
        check(DuelDefaults.load().size() == 1 && DuelDefaults.load().get(0).name.equals("Quick"), "made from the start screen and saved to the file");
        SwingUtilities.invokeAndWait(() -> { d.newDefault(); d.edName.setText("quick"); d.saveEditedDefault(); });
        check(d.editingDefault && d.edProblem.getText().contains("already"), "a second default with the same name is refused");
        SwingUtilities.invokeAndWait(() -> { d.edName.setText("Long match"); d.edList.setText("2, 3, #4, 5"); d.edPoints.setText("1, 2"); d.saveEditedDefault(); });
        check(d.edProblem.getText().contains("Points:"), "points that don't match the list are refused: " + d.edProblem.getText());
        SwingUtilities.invokeAndWait(() -> { d.edPoints.setText("1, 2, 3, 4"); d.edEnd.setSelectedIndex(2); d.saveEditedDefault(); });
        check(!d.editingDefault && d.presets.size() == 2, "second default saved");
        shot(d, "editor-closed");

        SwingUtilities.invokeAndWait(() -> { d.closeDefaults(); d.playRobot(); });
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {});
        shot(d, "lobby");
        SwingUtilities.invokeAndWait(d::openDefaults);
        check(d.saveLobbyDefaultButton.isVisible(), "from a lobby: 'save this lobby' button shows");
        // expand the first one for the picture
        SwingUtilities.invokeAndWait(() -> {
            for (Component c : all(d.defaultsListPanel)) if (c instanceof JButton && ((JButton) c).getText().equals("Show all settings")) { ((JButton) c).doClick(); break; }
        });
        shot(d, "defaults-lobby");
        SwingUtilities.invokeAndWait(() -> d.editDefault(1));
        shot(d, "editor");
        SwingUtilities.invokeAndWait(d::cancelEditDefault);
        SwingUtilities.invokeAndWait(() -> d.useDefault(0));
        Thread.sleep(300);
        SwingUtilities.invokeAndWait(() -> {});
        Duel.State s = d.st;
        check(d.defaultsFrom == null, "after Use, back in the lobby");
        check(s.baseSec[d.me] == 60 && s.baseSec[1 - d.me] == 25 && s.list.equals("1, 2, 2") && s.fixedSymbol(d.me) == 0,
                "Use in this lobby sets the lobby to \"Quick\"");
        check(!s.agreed[0] && !s.agreed[1] && s.message.contains("Quick"), "agreement reset; lobby says: " + s.message);
        shot(d, "lobby-after-use");
        // save the lobby's settings as a new default
        SwingUtilities.invokeAndWait(() -> { d.openDefaults(); d.newDefaultFromLobby(); d.edName.setText("From lobby"); d.saveEditedDefault(); });
        DuelDefaults.Preset fl = DuelDefaults.load().get(2);
        check(fl.myBase == 60 && fl.oppBase == 25 && fl.list.equals("1, 2, 2") && fl.look == DuelDefaults.LOOK_ME_X, "saving the lobby's settings keeps 'you' and 'opponent'");
        SwingUtilities.invokeAndWait(() -> d.deleteDefault(2, false));
        check(DuelDefaults.load().size() == 2, "delete removes it from the file");
        System.out.println(ok ? "ALL CHECKS PASSED" : "SOME CHECKS FAILED");
        System.exit(0);
    }

    static DuelDefaults.Preset named(DuelDefaults.Preset p, String n) { p.name = n; return p; }

    static List<Component> all(Container c) {
        List<Component> out = new ArrayList<>();
        for (Component k : c.getComponents()) { out.add(k); if (k instanceof Container) out.addAll(all((Container) k)); }
        return out;
    }

    static void shot(JComponent c, String name) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                c.setSize(1100, 820);
                inval(c);
                c.validate();
                layout(c);
                BufferedImage img = new BufferedImage(1100, 820, BufferedImage.TYPE_INT_RGB);
                Graphics2D gr = img.createGraphics(); c.printAll(gr); gr.dispose();
                javax.imageio.ImageIO.write(img, "png", new File("/tmp/gt/def-" + name + ".png"));
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
    static void inval(Component c) { c.invalidate(); if (c instanceof Container) for (Component k : ((Container) c).getComponents()) inval(k); }
    static void layout(Component c) { c.doLayout(); if (c instanceof Container) for (Component k : ((Container) c).getComponents()) layout(k); }
}
