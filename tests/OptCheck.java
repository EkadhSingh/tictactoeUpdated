import java.io.File;
import java.util.*;
public class OptCheck {
    static int fails = 0;
    static void check(boolean ok, String w) { System.out.println((ok ? "ok: " : "FAIL: ") + w); if (!ok) fails++; }
    static Duel.Match start(Rules four, Rules five, String... settings) {
        Duel.Match m = new Duel.Match(four, five, "Host", new Random(3));
        m.guestJoined("Guest");
        for (int i = 0; i < settings.length; i += 2) { String e = m.handle(0, new String[]{"SET", settings[i], settings[i + 1]}, 0); if (e != null) System.out.println("set " + settings[i] + ": " + e); }
        m.handle(0, new String[]{"AGREE", "1"}, 0);
        m.handle(1, new String[]{"AGREE", "1"}, 0);
        return m;
    }
    /** A winning move for the side to move that is NOT the fastest (or -1). */
    static int[] slowerWin(Rules r, long b) {
        int me = r.turn(b);
        for (long nx : r.moves(b)) if (r.lineStatus(nx) == 0 && r.result(nx) == me + 1 && r.distance(nx) > r.distance(b) - 1) return r.moveBetween(b, nx);
        return null;
    }
    public static void main(String[] a) throws Exception {
        Boards b = new Boards();
        Rules four = new Rules.Four(b), five = new Rules.Five(new File(a[0]), null);
        Duel.Match m = null;
        for (int seed = 0; seed < 200; seed++) {      // find a puzzle that has a slower winning move to test with
            Duel.Match t0 = new Duel.Match(four, five, "Host", new Random(seed));
            t0.guestJoined("Guest");
            for (String[] kv : new String[][]{{"list", "#3"}, {"gapmode", "0"}, {"gapsec", "0"}, {"base0", "30"}, {"base1", "30"},
                    {"atkbonus", "20"}, {"definc", "5"}, {"defbonus", "7"}, {"atkinc", "2"}}) t0.handle(0, new String[]{"SET", kv[0], kv[1]}, 0);
            t0.handle(0, new String[]{"AGREE", "1"}, 0);
            t0.handle(1, new String[]{"AGREE", "1"}, 0);
            if (slowerWin(five, t0.s.board) != null) { m = t0; break; }
        }
        Duel.State s = m.s;
        int att = s.attacker, def = 1 - att;
        check(s.clockMs[att] == 50_000 && s.clockMs[def] == 37_000, "bonus time: attacker 30+20 s, defender 30+7 s");
        Rules r = five;
        int[] slow = slowerWin(r, s.board);
        s = m.s; att = s.attacker; def = 1 - att;
        // standard: a slower win ends it
        if (slow != null) {
            m.handle(att, new String[]{"MOVE", "" + slow[0], "" + slow[1]}, 0);
            check(!s.results.isEmpty() && !s.results.get(0).attackerWon, "without the option, a slower winning move ends the puzzle as held");
        }
        // the one "how a minigame ends" dropdown sets both flags
        for (int v = 0; v < 4; v++) {
            Duel.Match e = start(four, five, "endmode", "" + v);
            check(e.s.toEnd == (v >= 2) && e.s.noLimit == (v % 2 == 1), "endmode " + v + " sets played-to-the-end and no-move-limit");
        }
        // no move limit
        Duel.Match n = null;
        for (int seed = 0; seed < 200 && n == null; seed++) {
            Duel.Match t0 = new Duel.Match(four, five, "Host", new Random(seed));
            t0.guestJoined("Guest");
            for (String[] kv : new String[][]{{"list", "#3"}, {"gapmode", "0"}, {"gapsec", "0"}, {"nolimit", "1"}, {"atkinc", "2"}, {"definc", "5"}})
                t0.handle(0, new String[]{"SET", kv[0], kv[1]}, 0);
            t0.handle(0, new String[]{"AGREE", "1"}, 0);
            t0.handle(1, new String[]{"AGREE", "1"}, 0);
            if (slowerWin(five, t0.s.board) != null) n = t0;
        }
        s = n.s; att = s.attacker; def = 1 - att;
        slow = slowerWin(r, s.board);
        long c0 = s.clockMs[att];
        if (slow != null) {
            n.handle(att, new String[]{"MOVE", "" + slow[0], "" + slow[1]}, 0);
            check(s.results.isEmpty() && Duel.PLAY.equals(s.phase), "no move limit: a slower winning move keeps the puzzle going");
            check(s.clockMs[att] == c0 + 2000, "attacker gets their bonus increment (+2 s)");
            // defender replies with its best move; then check its increment
            long d0 = s.clockMs[def];
            long reply = new GameGUI.MoveEval() == null ? 0 : 0;
            for (long nx : r.moves(s.board)) { int[] mv = r.moveBetween(s.board, nx); if (n.handle(def, new String[]{"MOVE", "" + mv[0], "" + mv[1]}, 0) == null) break; }
            check(s.clockMs[def] == d0 + 5000 || !Duel.PLAY.equals(s.phase), "defender gets their bonus increment (+5 s)");
        }
        // toEnd + noLimit: playing past the length doesn't end it
        Duel.Match t = start(four, five, "list", "1", "gapmode", "0", "gapsec", "0", "nolimit", "1", "toend", "1");
        s = t.s; att = s.attacker; def = 1 - att;
        // the attacker plays a non-winning move on a 1-move puzzle (movesLeft hits 0)
        int[] nonWin = null;
        for (long nx : four.moves(s.board)) if (four.lineStatus(nx) == 0) { nonWin = four.moveBetween(s.board, nx); break; }
        t.handle(att, new String[]{"MOVE", "" + nonWin[0], "" + nonWin[1]}, 0);
        check(s.results.isEmpty() && s.movesLeft <= 0 && Duel.PLAY.equals(s.phase), "played to the end with no limit: going past the length doesn't end it");
        Duel.State copy = Duel.State.decode(s.encode());
        check(copy.noLimit && copy.toEnd, "the new settings reach the other device");
        // Rematch: the other player is marked as still on the end screen until they come back
        Duel.Match e = start(four, five, "list", "1", "gapmode", "0", "gapsec", "0");
        for (int k = 0; k < 4 && !Duel.OVER.equals(e.s.phase); k++) { e.tick(100_000_000L * (k + 1)); }
        check(Duel.OVER.equals(e.s.phase), "a short match ends");
        e.handle(0, new String[]{"LOBBY"}, 0);
        check(Duel.LOBBY.equals(e.s.phase) && e.s.atEnd[1] && !e.s.atEnd[0], "host goes back: the guest is marked as still on the end screen");
        e.handle(1, new String[]{"HERE"}, 0);
        check(!e.s.atEnd[1] && e.s.message.contains("back in the lobby"), "guest comes back: \"" + e.s.message + "\"");
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
    }
}
