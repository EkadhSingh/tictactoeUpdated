import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Picks the computer's move like a person would, without ever changing the result: only moves that are best with
 * perfect play are considered (fastest win, else a draw, else the slowest loss), and among those:
 * <p>
 * <b>Losing</b> (every move loses; the opponent is the "attacker"):
 * <ol>
 *   <li>Hardest win to find. For each candidate, count the attacker's replies that keep their fastest win. A reply
 *       that makes a threat (two in a row with a piece ready to fill the gap) is easy to see and counts 2; a quiet
 *       reply (winning by zugzwang, no visible threat) counts 1. Fewer points = harder to find.</li>
 *   <li>Hit back: a move that makes our own threat (three in a row next move if they ignore it) takes 1 point off.</li>
 *   <li>Ties: block (move into the gap of their two in a row), then stay near their pieces, then at random.</li>
 * </ol>
 * <b>Winning</b> (play the most forcing of the fastest wins):
 * <ol>
 *   <li>Fewest safe replies: count the opponent's replies after which we can't make three in a row at once. Fewer =
 *       more forcing (0 = every reply loses at once).</li>
 *   <li>Ties: keep the win easy to follow up (the most fastest-winning moves left against their best defence), then
 *       at random.</li>
 * </ol>
 * <b>Drawn</b>: any drawing move, at random (no human rule yet).
 */
public final class Humanlike {
    private Humanlike() {
    }

    /** One of the best moves, with the numbers the rules look at. */
    public static final class Candidate {
        public long next;
        public int from, to;
        // losing
        /** Attacker replies that keep their fastest win: easy to see (make a threat) and quiet ones. */
        public int obviousReplies, quietReplies;
        public boolean counterThreat, block;
        /** Squares (king steps) from the moved piece to the nearest opposing piece. */
        public int near;
        // winning
        public boolean winsAtOnce;
        /** Opponent replies after which we can't make three in a row at once. */
        public int safeReplies;
        /** Our fastest-winning moves left against their best defence. */
        public int followUps;
        /** The number the first rule ranks by (lower = preferred). */
        public int score;

        public int findability() {
            return 2 * obviousReplies + quietReplies;
        }
    }

    public static final int WINNING = 1, DRAWN = 0, LOSING = -1;

    /** The chosen move and everything needed to explain it. */
    public static final class Choice {
        public long move = -1;
        public int situation;
        /** Best moves with perfect play, in the order the rules rank them (the chosen one first unless tied at random). */
        public final List<Candidate> candidates = new ArrayList<>();
        /** How many moves at the front of the list are tied on every rule (one of them is picked at random). */
        public int tied;
        /** Which rule separated the chosen move from the next one, in words. */
        public String decidedBy = "";
        /** All legal moves, and how many of them are best with perfect play. */
        public int legalMoves;
    }

    public static Choice choose(Rules r, long pos, Random rnd) {
        Choice ch = new Choice();
        long[] moves = r.moves(pos);
        ch.legalMoves = moves.length;
        if (moves.length == 0 || r.lineStatus(pos) != 0) return ch;
        int me = r.turn(pos), op = 1 - me;

        // Best value with perfect play, and the moves that reach it
        long bestKey = Long.MIN_VALUE;
        long[] keys = new long[moves.length];
        for (int i = 0; i < moves.length; i++) {
            keys[i] = valueKey(r, moves[i], me);
            bestKey = Math.max(bestKey, keys[i]);
        }
        ch.situation = bestKey > 0 ? WINNING : bestKey == 0 ? DRAWN : LOSING;
        for (int i = 0; i < moves.length; i++) {
            if (keys[i] != bestKey) continue;
            Candidate c = new Candidate();
            c.next = moves[i];
            int[] mv = r.moveBetween(pos, moves[i]);
            c.from = mv[0];
            c.to = mv[1];
            ch.candidates.add(c);
        }

        Comparator<Candidate> order;
        if (ch.situation == LOSING) {
            for (Candidate c : ch.candidates) {
                int need = r.distance(c.next) - 1;     // plies the attacker still needs after their reply
                for (long g : r.moves(c.next)) {
                    boolean keepsWin = (r.lineStatus(g) & (op + 1)) != 0
                            || (need > 0 && r.lineStatus(g) == 0 && r.result(g) == op + 1 && r.distance(g) == need);
                    if (!keepsWin) continue;
                    if ((r.lineStatus(g) & (op + 1)) != 0 || threatens(r, g, op)) c.obviousReplies++;
                    else c.quietReplies++;
                }
                c.counterThreat = threatens(r, c.next, me);
                c.block = blocksTwo(r, pos, c.to, op);
                c.near = nearest(r, c.next, c.to, op);
                c.score = c.findability() - (c.counterThreat ? 1 : 0);
            }
            order = Comparator.<Candidate>comparingInt(c -> c.score)
                    .thenComparing(c -> !c.block)
                    .thenComparingInt(c -> c.near);
        } else if (ch.situation == WINNING) {
            for (Candidate c : ch.candidates) {
                if ((r.lineStatus(c.next) & (me + 1)) != 0) {
                    c.winsAtOnce = true;
                    continue;
                }
                int worst = -1;                         // the opponent's longest hold-out among their replies
                List<Long> best = new ArrayList<>();
                for (long g : r.moves(c.next)) {
                    if (!canWinAtOnce(r, g, me)) c.safeReplies++;
                    int d = r.lineStatus(g) != 0 ? -1 : r.distance(g);
                    if (d > worst) {
                        worst = d;
                        best.clear();
                    }
                    if (d == worst) best.add(g);
                }
                int follow = Integer.MAX_VALUE;
                for (long g : best) follow = Math.min(follow, fastestWins(r, g, me));
                c.followUps = follow == Integer.MAX_VALUE ? 0 : follow;
                c.score = c.safeReplies;
            }
            order = Comparator.<Candidate>comparingInt(c -> c.score)
                    .thenComparing(Comparator.<Candidate>comparingInt(c -> c.followUps).reversed());
        } else {
            order = (a, b) -> 0;
        }
        ch.candidates.sort(order.thenComparingInt(c -> c.from).thenComparingInt(c -> c.to));

        // Moves tied on every rule: pick one at random
        int tied = 1;
        while (tied < ch.candidates.size() && order.compare(ch.candidates.get(0), ch.candidates.get(tied)) == 0) tied++;
        ch.tied = tied;
        Candidate pick = ch.candidates.get(rnd == null ? 0 : rnd.nextInt(tied));
        ch.candidates.remove(pick);
        ch.candidates.add(0, pick);
        ch.move = pick.next;
        ch.decidedBy = decidedBy(ch);
        return ch;
    }

    /** Which rule set the chosen move apart from the best of the rest. */
    private static String decidedBy(Choice ch) {
        if (ch.candidates.size() == 1) return "it's the only best move";
        if (ch.tied == ch.candidates.size()) {
            return ch.situation == DRAWN ? "drawn: any drawing move, picked at random"
                    : "every best move scores the same: picked at random";
        }
        Candidate a = ch.candidates.get(0), b = ch.candidates.get(ch.tied);
        if (ch.situation == LOSING) {
            if (a.score != b.score) return "hardest win to find (lowest score)";
            if (a.block != b.block) return "tie on score: it blocks your two in a row";
            return "tie on score and blocking: it stays nearest your pieces";
        }
        if (a.score != b.score) return "most forcing (fewest safe replies)";
        return "tie on forcing: it keeps the most ways to finish";
    }

    /**
     * Sorts moves by result for the side to move: wins (faster = bigger), then draws (0), then losses (slower = bigger).
     */
    static long valueKey(Rules r, long child, int me) {
        int ls = r.lineStatus(child);
        if ((ls & (me + 1)) != 0) return 1000;          // makes three in a row
        int res = r.result(child);
        if (res == 0) return 0;
        int plies = r.distance(child) + 1;
        return res == me + 1 ? 1000 - plies : -1000 + plies;
    }

    /** {@code side} could make three in a row with one move if it were its turn (a visible threat). */
    static boolean threatens(Rules r, long pos, int side) {
        for (int[] line : r.lines) {
            int own = 0, gap = -1;
            for (int s : line) {
                int o = r.ownerOf(pos, s);
                if (o == side) own++;
                else if (o < 0) gap = s;
            }
            if (own != 2 || gap < 0) continue;
            for (int nb : r.neighbours(gap)) {
                if (r.ownerOf(pos, nb) == side && nb != line[0] && nb != line[1] && nb != line[2]) return true;
            }
        }
        return false;
    }

    /** The side to move ({@code me}) has a move that makes three in a row. */
    static boolean canWinAtOnce(Rules r, long pos, int me) {
        if (r.lineStatus(pos) != 0) return false;
        for (long g : r.moves(pos)) if ((r.lineStatus(g) & (me + 1)) != 0) return true;
        return false;
    }

    /** How many moves keep the fastest win for the side to move ({@code me}); 0 if it isn't winning. */
    static int fastestWins(Rules r, long pos, int me) {
        if (r.lineStatus(pos) != 0) return 0;
        long best = 0;
        int count = 0;
        for (long g : r.moves(pos)) {
            long k = valueKey(r, g, me);
            if (k <= 0) continue;
            if (k > best) {
                best = k;
                count = 0;
            }
            if (k == best) count++;
        }
        return count;
    }

    /** Before our move, {@code square} was the empty gap of a line where {@code side} had two pieces. */
    static boolean blocksTwo(Rules r, long before, int square, int side) {
        for (int[] line : r.lines) {
            if (line[0] != square && line[1] != square && line[2] != square) continue;
            int own = 0;
            for (int s : line) if (s != square && r.ownerOf(before, s) == side) own++;
            if (own == 2) return true;
        }
        return false;
    }

    /** King steps from {@code square} to the nearest piece of {@code side}. */
    static int nearest(Rules r, long pos, int square, int side) {
        int best = Integer.MAX_VALUE, rr = (square - 1) / r.n, cc = (square - 1) % r.n;
        for (int s = 1; s <= r.squares(); s++) {
            if (r.ownerOf(pos, s) != side) continue;
            int d = Math.max(Math.abs((s - 1) / r.n - rr), Math.abs((s - 1) % r.n - cc));
            best = Math.min(best, d);
        }
        return best == Integer.MAX_VALUE ? 0 : best;
    }
}
