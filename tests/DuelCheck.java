import java.io.File;
import java.util.*;
public class DuelCheck {
    static int fails = 0;
    static void check(boolean ok, String w) { System.out.println((ok ? "ok: " : "FAIL: ") + w); if (!ok) fails++; }
    public static void main(String[] a) throws Exception {
        Boards b = new Boards();
        Rules four = new Rules.Four(b), five = new Rules.Five(new File(a[0]), null);
        check(Arrays.equals(Duel.parseList("1, #2, 3,#12"), new int[]{1, 102, 3, 112}), "list \"1, #2, 3,#12\" parses");
        for (String bad : new String[]{"#13", "12", "1 #2", "#", "1,,2"}) {
            boolean threw = false; try { Duel.parseList(bad); } catch (IllegalArgumentException e) { threw = true; }
            check(threw, "\"" + bad + "\" is refused");
        }
        check(Duel.attackLength(103, 20) == 12 && Duel.attackLength(3, 20) == 11, "penalties cap at 12 on 5x5 and 11 on 4x4");
        Random rnd = new Random(7);
        long now = 0;
        Duel.Match m = new Duel.Match(four, five, "Host", rnd);
        m.guestJoined("Guest");
        m.handle(0, new String[]{"SET", "list", "#1, #3, 2, #12, #6"}, now);
        m.handle(0, new String[]{"SET", "gapmode", "0"}, now);
        m.handle(0, new String[]{"SET", "gapsec", "0"}, now);
        m.handle(0, new String[]{"AGREE", "1"}, now);
        m.handle(1, new String[]{"AGREE", "1"}, now);
        int[] sizes = {5, 5, 5, 5, 4, 4, 5, 5, 5, 5};
        int[] lens = {1, 1, 3, 3, 2, 2, 12, 12, 6, 6};
        int played = 0;
        while (!Duel.OVER.equals(m.s.phase) && played < 20) {
            Duel.State s = m.s;
            int g = s.index;
            played++;
            Rules r = s.size == 5 ? five : four;
            check(s.size == sizes[g] && s.n == lens[g], "minigame " + (g + 1) + ": " + s.size + "x" + s.size + ", win in " + s.n);
            check(r.result(s.board) == s.symbolOf(s.attacker) + 1 && r.distance(s.board) == 2 * s.n - 1 && r.turn(s.board) == s.symbolOf(s.attacker),
                  "  the puzzle is a win in " + s.n + " for the attacker's side");
            Duel.State copy = Duel.State.decode(s.encode());
            check(copy.size == s.size && copy.board == s.board, "  board and size survive the trip to the other device");
            String err = m.handle(s.attacker, new String[]{"MOVE", "1", "25"}, now);
            check(err != null, "  an illegal move is refused (" + err + ")");
            for (long nx : r.moves(s.board)) {
                if (r.result(nx) == s.symbolOf(s.attacker) + 1 && r.distance(nx) == r.distance(s.board) - 1) {
                    int[] mv = r.moveBetween(s.board, nx);
                    err = m.handle(s.attacker, new String[]{"MOVE", "" + mv[0], "" + mv[1]}, now);
                    break;
                }
            }
            check(err == null, "  the best first move is accepted");
            if (m.s.index == g && Duel.PLAY.equals(m.s.phase)) {     // still going: let the defender's clock run out
                now += 10_000_000;
                m.tick(now);
            }
        }
        check(m.s.results.size() == played, "every minigame played has a result (" + played + ", match " + m.s.phase + ")");
        check(m.s.results.get(0).size == 5 && m.s.results.get(Math.min(4, played - 1)).size == sizes[Math.min(4, played - 1)],
              "results remember each minigame's board");
        Duel.State copy = Duel.State.decode(m.s.encode());
        check(copy.results.get(2).size == 5 && copy.results.get(2).start == m.s.results.get(2).start, "results keep the board size and start through encoding");
        // host without the 5x5 file
        Duel.Match noFive = new Duel.Match(four, null, "Host", rnd);
        noFive.guestJoined("Guest");
        noFive.handle(0, new String[]{"SET", "list", "1, #2"}, 0);
        String e = noFive.handle(0, new String[]{"AGREE", "1"}, 0);
        check(e != null && e.contains("5x5"), "a host without the 5x5 file can't start a list with # entries");
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
    }
}
