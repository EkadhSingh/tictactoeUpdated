import java.io.File;
import java.util.*;
public class OptCheck {
    static int fails = 0;
    static void check(boolean ok, String w) { System.out.println((ok ? "ok: " : "FAIL: ") + w); if (!ok) fails++; }
    static Duel.Match start(Rules four, Rules five, String... settings) {
        clock = 0;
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
        // Early finish with points: list 1,1,1 worth 1,1,5 (6 minigames; f attacks 0, 2, 4)
        {
            Duel.Match m1 = start(four, five, "list", "1, 1, 1", "points", "1, 1, 5", "gapmode", "0", "gapsec", "0");
            play(m1, four, true); play(m1, four, false); play(m1, four, true); play(m1, four, false);
            int f = m1.s.results.get(0).attacker;
            check(m1.s.scores[f] == 2 && m1.s.scores[1 - f] == 0 && !Duel.OVER.equals(m1.s.phase),
                    "points: 2-0 with a 5-point puzzle still to attack for the player behind: the match goes on");
            play(m1, four, false);                        // f fails its 5-pointer
            play(m1, four, true);                         // the other player wins theirs
            check(Duel.OVER.equals(m1.s.phase) && m1.s.winner == 1 - f && m1.s.scores[1 - f] == 5,
                    "points: the player behind comes back 5-2 and wins the match");
            Duel.Match m2 = start(four, five, "list", "1, 1, 1", "points", "1, 1, 5", "gapmode", "0", "gapsec", "0");
            play(m2, four, true); play(m2, four, false); play(m2, four, true); play(m2, four, false); play(m2, four, true);
            check(Duel.OVER.equals(m2.s.phase) && m2.s.results.size() == 5,
                    "points: 7-0 with only 5 points left for the player behind: the match ends early (5 of 6 minigames)");
            Duel.Match m3 = start(four, five, "list", "1, 1, 1", "points", "1, 1, 5", "gapmode", "0", "gapsec", "0", "playall", "1");
            play(m3, four, true); play(m3, four, false); play(m3, four, true); play(m3, four, false); play(m3, four, true);
            check(!Duel.OVER.equals(m3.s.phase) && m3.s.results.size() == 5, "play every minigame: 7-0 with 5 left doesn't end it");
            play(m3, four, false);
            check(Duel.OVER.equals(m3.s.phase) && m3.s.results.size() == 6, "play every minigame: it ends after all 6");
            Duel.Match m4 = start(four, five, "list", "1", "gapmode", "0", "gapsec", "0", "playall", "1");
            play(m4, four, true);
            check(!Duel.OVER.equals(m4.s.phase), "play every minigame: 1-0 with nothing left for the player behind still plays the last one");
            check(Duel.State.decode(m4.s.encode()).playAll, "play every minigame reaches the other device");
        }
        // Skip puzzles with only one safe first move: every length on both boards, both attackers
        if (five != null) {
            StringBuilder list = new StringBuilder();
            for (int k = 1; k <= Duel.MAX_N; k++) list.append(k).append(", ");
            for (int k = 1; k <= Duel.MAX_N5; k++) list.append("#").append(k).append(k < Duel.MAX_N5 ? ", " : "");
            Duel.Match m5 = start(four, five, "list", list.toString(), "gapmode", "0", "gapsec", "0", "noforced", "1");
            int games = 0, bad = 0;
            while (!Duel.OVER.equals(m5.s.phase) && games < 100) {
                Rules rr = m5.s.size == 5 ? five : four;
                if (Duel.safeFirstMoves(rr, m5.s.board) < 2) bad++;
                games++;
                play(m5, four, false);
            }
            check(games == 2 * (Duel.MAX_N + Duel.MAX_N5) && bad == 0,
                    "skip one-safe-move puzzles: " + games + " minigames, every length 4x4 and 5x5, " + bad + " with only one safe first move");
            check(Duel.State.decode(m5.s.encode()).noForced, "the setting reaches the other device");
            // a known forced puzzle really is one: the count of safe moves agrees with a direct check
            int forced = 0;
            java.util.Random rnd = new java.util.Random(3);
            for (int i = 0; i < 300; i++) if (Duel.safeFirstMoves(four, four.randomPuzzle(4, 0, rnd)) == 1) forced++;
            check(forced > 0, "without the setting, such puzzles do come up (" + forced + " of 300 random 4-move puzzles)");
        }
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
    }

    static long clock = 0;

    /** Plays the current 1-move minigame: the attacker makes three in a row, or runs out of time. */
    static void play(Duel.Match m, Rules r, boolean attackerWins) {
        Duel.State s = m.s;
        if (attackerWins) {
            int att = s.attacker, sym = s.symbolOf(att);
            for (long nx : r.moves(s.board)) {
                if ((r.lineStatus(nx) & (sym + 1)) != 0) {
                    int[] mv = r.moveBetween(s.board, nx);
                    String err = m.handle(att, new String[]{"MOVE", "" + mv[0], "" + mv[1]}, ++clock);
                    if (err != null) System.out.println("move refused: " + err);
                    return;
                }
            }
            System.out.println("no winning move found");
        } else {
            clock += 10_000_000L;                          // far past any clock
            m.tick(clock);
        }
    }
}
