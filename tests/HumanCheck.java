import java.io.File;
import java.util.*;

/**
 * Humanlike move choice: never changes the result (always a best move with perfect play), on 4x4 and 5x5; and the
 * numbers it ranks by, checked against a direct count on some positions. Prints a few example choices.
 */
public class HumanCheck {
    static int fails;
    static void check(boolean c, String what) { System.out.println((c ? "ok: " : "FAIL: ") + what); if (!c) fails++; }
    public static void main(String[] a) throws Exception {
        Rules four = new Rules.Four(new Boards());
        Rules five = a.length > 0 ? new Rules.Five(new File(a[0]), null) : null;
        Random rnd = new Random(7);
        for (Rules r : five == null ? new Rules[]{four} : new Rules[]{four, five}) {
            int n = 0, bad = 0, losing = 0, winning = 0, changed = 0;
            long t0 = System.nanoTime();
            double worstMs = 0;
            for (int i = 0; i < 4000; i++) {
                long p = r == four ? r.fromNumber(rnd.nextInt(900900)) : r.randomPuzzle(1 + rnd.nextInt(6), rnd.nextInt(2), rnd);
                if (r == four && (r.lineStatus(p) != 0 || r.moves(p).length == 0)) continue;
                // also look at the defender's side of puzzles: one best attacking move in
                if (r != four && rnd.nextBoolean()) {
                    long[] ms = r.moves(p);
                    long best = ms[0], bk = Long.MIN_VALUE;
                    for (long m : ms) { long k = Humanlike.valueKey(r, m, r.turn(p)); if (k > bk) { bk = k; best = m; } }
                    if (r.lineStatus(best) != 0 || r.moves(best).length == 0) continue;
                    p = best;
                }
                long s = System.nanoTime();
                Humanlike.Choice ch = Humanlike.choose(r, p, rnd);
                worstMs = Math.max(worstMs, (System.nanoTime() - s) / 1e6);
                n++;
                long bk = Long.MIN_VALUE;
                for (long m : r.moves(p)) bk = Math.max(bk, Humanlike.valueKey(r, m, r.turn(p)));
                if (Humanlike.valueKey(r, ch.move, r.turn(p)) != bk) bad++;
                if (ch.situation == Humanlike.LOSING) losing++;
                if (ch.situation == Humanlike.WINNING) winning++;
                if (ch.tied < ch.candidates.size()) changed++;
            }
            check(bad == 0, r.n + "x" + r.n + ": " + n + " positions (" + losing + " losing, " + winning + " winning), always a best move; "
                    + changed + " where the rules narrowed the choice; slowest " + String.format("%.1f", worstMs) + " ms");
        }
        // Example: a 4x4 position where the side to move loses in 2, with several ways to do so
        int shown = 0;
        for (int b = 0; b < 900900 && shown < 2; b += 7) {
            long p = four.fromNumber(b);
            if (four.lineStatus(p) != 0 || four.moves(p).length == 0) continue;
            Humanlike.Choice ch = Humanlike.choose(four, p, null);
            if (ch.situation != Humanlike.LOSING || ch.candidates.size() < 4) continue;
            Humanlike.Candidate first = ch.candidates.get(0), last = ch.candidates.get(ch.candidates.size() - 1);
            if (last.score - first.score < 4) continue;
            shown++;
            System.out.println("\nExample (losing), board " + b + ", " + (four.turn(p) == 0 ? "X" : "O") + " to move:");
            print(four, p);
            for (Humanlike.Candidate c : ch.candidates)
                System.out.printf("  %s-%s score %d (easy %d, quiet %d, threat %s, block %s, near %d)%n", four.sq(c.from), four.sq(c.to),
                        c.score, c.obviousReplies, c.quietReplies, c.counterThreat, c.block, c.near);
            System.out.println("  -> " + ch.decidedBy);
        }
        shown = 0;
        for (int b = 3; b < 900900 && shown < 1; b += 11) {
            long p = four.fromNumber(b);
            if (four.lineStatus(p) != 0 || four.moves(p).length == 0) continue;
            Humanlike.Choice ch = Humanlike.choose(four, p, null);
            if (ch.situation != Humanlike.WINNING || ch.candidates.size() < 3 || ch.candidates.get(0).winsAtOnce) continue;
            if (ch.candidates.get(ch.candidates.size() - 1).safeReplies - ch.candidates.get(0).safeReplies < 2) continue;
            shown++;
            System.out.println("\nExample (winning), board " + b + ", " + (four.turn(p) == 0 ? "X" : "O") + " to move, wins in " + (four.distance(p) + 1) / 2 + ":");
            print(four, p);
            for (Humanlike.Candidate c : ch.candidates)
                System.out.printf("  %s-%s safe replies %d, follow-ups %d%n", four.sq(c.from), four.sq(c.to), c.safeReplies, c.followUps);
            System.out.println("  -> " + ch.decidedBy);
        }
        System.out.println(fails == 0 ? "\nALL CHECKS PASSED" : fails + " FAILED");
    }
    static void print(Rules r, long p) {
        for (int row = 0; row < r.n; row++) {
            StringBuilder sb = new StringBuilder("    " + (r.n - row) + " ");
            for (int c = 0; c < r.n; c++) { int o = r.ownerOf(p, row * r.n + c + 1); sb.append(o == 0 ? "X " : o == 1 ? "O " : ". "); }
            System.out.println(sb);
        }
        StringBuilder f = new StringBuilder("      ");
        for (int c = 0; c < r.n; c++) f.append((char) ('A' + c)).append(' ');
        System.out.println(f);
    }
}
