import java.io.File;
import java.nio.file.Files;
import java.util.*;

/**
 * Duel saving (DuelLog): a match run through the referee, every state fed to the logger as a screen would see it;
 * the file must hold the match, each minigame, every move (with think time and values) and the results. Uses a
 * temporary folder, never the real duel-logs.
 */
public class DuelLogCheck {
    static int fails;
    static void check(boolean c, String what) { System.out.println((c ? "ok: " : "FAIL: ") + what); if (!c) fails++; }
    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("duel-logs").toFile();
        System.setProperty("threeinarow.duellogs", dir.getPath());
        Rules four = new Rules.Four(new Boards());
        Rules five = a.length > 0 ? new Rules.Five(new File(a[0]), null) : null;
        DuelLog log = DuelLog.create();
        check(log != null, "saving is on when the folder exists");
        Duel.Match m = new Duel.Match(four, five, "Ann", new Random(4));
        m.guestJoined("Bo \"B\"");
        long now = 0;
        m.handle(0, new String[]{"SET", "list", "1, 2"}, now);
        m.handle(0, new String[]{"SET", "gapmode", "0"}, now);
        m.handle(0, new String[]{"SET", "gapsec", "0"}, now);
        feed(log, m, four, five);
        m.handle(0, new String[]{"AGREE", "1"}, now);
        m.handle(1, new String[]{"AGREE", "1"}, now);
        feed(log, m, four, five);
        int moves = 0;
        while (!Duel.OVER.equals(m.s.phase) && moves < 200) {
            Rules r = m.s.size == 5 ? five : four;
            int player = m.s.playerOfSymbol(r.turn(m.s.board));
            long best = new Humanlike.Choice().move;
            best = Humanlike.choose(r, m.s.board, null).move;
            int[] mv = r.moveBetween(m.s.board, best);
            now += 1500;                                  // every move takes 1.5 s
            m.tick(now);
            String err = m.handle(player, new String[]{"MOVE", "" + mv[0], "" + mv[1]}, now);
            if (err != null) { System.out.println("move refused: " + err); break; }
            moves++;
            feed(log, m, four, five);
            feed(log, m, four, five);                     // the same state twice (regular clock sync) adds nothing
        }
        File[] files = dir.listFiles();
        check(files != null && files.length == 1, "one file for the match: " + (files == null ? "none" : files[0].getName()));
        List<String> lines = Files.readAllLines(files[0].toPath());
        long matchL = lines.stream().filter(l -> l.contains("\"type\":\"match\"")).count();
        long mini = lines.stream().filter(l -> l.contains("\"type\":\"minigame\"")).count();
        long mv = lines.stream().filter(l -> l.contains("\"type\":\"move\"")).count();
        long res = lines.stream().filter(l -> l.contains("\"type\":\"result\"")).count();
        long end = lines.stream().filter(l -> l.contains("\"type\":\"end\"")).count();
        check(matchL == 1 && mini == m.s.results.size() && res == m.s.results.size() && end == 1,
                "match, " + mini + " minigames, " + res + " results, end line");
        check(mv == moves, mv + " move lines for " + moves + " moves played (none doubled)");
        String first = lines.stream().filter(l -> l.contains("\"type\":\"move\"")).findFirst().orElse("");
        check(first.contains("\"thinkMs\":1500") && first.contains("\"role\":\"attacker\"") && first.contains("\"bestValue\""),
                "a move line has the think time, the role and the values: " + first);
        check(lines.get(0).contains("Bo \\\"B\\\""), "names are escaped in the JSON");
        // the robot test mode and a computer without the folder save nothing
        System.clearProperty("threeinarow.duellogs");
        System.setProperty("threeinarow.duellogs", new File(dir, "missing").getPath());
        check(DuelLog.create() == null, "no folder: saving is off");
        for (String l : lines.subList(0, Math.min(6, lines.size()))) System.out.println("  " + l);
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
    }
    static void feed(DuelLog log, Duel.Match m, Rules four, Rules five) {
        log.onState(Duel.State.decode(m.s.encode()), four, five, 0);
    }
}
