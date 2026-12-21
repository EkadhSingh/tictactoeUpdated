import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Saves duels between two people for studying how people play (to make the computer more humanlike).
 * <p>
 * It's on only when a folder named {@code duel-logs} exists in the project folder (next to src/ and the solved
 * files), or where the system property {@code threeinarow.duellogs} points. That folder is in .gitignore, so only the
 * computer that has it saves anything. Robot test matches are never saved. Both players see in the lobby who saves.
 * <p>
 * One file per match, {@code duel-logs/<date>_<host>-vs-<guest>.jsonl}: one JSON object per line. Each minigame is
 * written as soon as it ends (so a crash loses at most the minigame being played):
 * <ul>
 *   <li>{@code match}: when, who, this computer's side, the settings that matter;</li>
 *   <li>{@code minigame}: board size, attacker, move limit (the puzzle's length plus any penalty), position;</li>
 *   <li>{@code move}: the position before, the move, who played it (attacker/defender, name, symbol), how long they
 *       took (their clock time), their clock and the attacker's moves left after it, whether the defender could see
 *       the engine, and its value next to the best value (e.g. "win 2" vs "win 2", "loss 3" vs "draw");</li>
 *   <li>{@code result}: who won the minigame and why; {@code end}: the final score.</li>
 * </ul>
 */
public class DuelLog {
    private final File dir;
    private Writer out;
    private int lastResults;
    private String lastPhase = "";

    private DuelLog(File dir) {
        this.dir = dir;
    }

    /** The folder duels are saved in, or null if saving is off on this computer. */
    static File folder() {
        String over = System.getProperty("threeinarow.duellogs");
        if (over != null && !over.isEmpty()) {
            File f = new File(over);
            return f.isDirectory() ? f : null;
        }
        File[] starts = {new File("."), classesDir()};
        for (File start : starts) {
            for (File d = start == null ? null : start.getAbsoluteFile(); d != null; d = d.getParentFile()) {
                File f = new File(d, "duel-logs");
                if (f.isDirectory()) return f;
                if (new File(d, "src").isDirectory()) break;   // the project folder: don't look above it
            }
        }
        return null;
    }

    private static File classesDir() {
        try {
            return new File(DuelLog.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (Exception e) {
            return null;
        }
    }

    /** A logger if saving is on here, else null. */
    static DuelLog create() {
        File d = folder();
        return d == null ? null : new DuelLog(d);
    }

    String folderPath() {
        return dir.getPath();
    }

    /**
     * Call with every state this computer sees (host or guest, in order). Each minigame is written when it ends, from
     * its result (which holds every move and its time), so nothing is missed even when the next puzzle starts at once.
     * {@code r4}/{@code r5}: the 4x4 and 5x5 rules; {@code me}: this computer's seat (0 host, 1 guest).
     */
    void onState(Duel.State s, Rules r4, Rules r5, int me) {
        try {
            boolean inMatch = !Duel.LOBBY.equals(s.phase) && !Duel.OVER.equals(s.phase);
            if (out == null && inMatch) start(s, me);
            if (out == null) {
                lastPhase = s.phase;
                return;
            }
            if (s.results.size() < lastResults) lastResults = 0;
            while (lastResults < s.results.size()) {
                Duel.Result res = s.results.get(lastResults);
                writeMinigame(s, res, lastResults, res.size == 5 ? r5 : r4, me);
                lastResults++;
            }
            if (Duel.OVER.equals(s.phase) || Duel.LOBBY.equals(s.phase)) {
                line("{\"type\":\"end\",\"finished\":" + Duel.OVER.equals(s.phase) + ",\"score\":[" + s.scores[0] + ","
                        + s.scores[1] + "],\"winner\":" + (s.winner == 2 ? "\"draw\"" : s.winner >= 0 ? q(s.names[s.winner]) : "null") + "}");
                close();
            }
            lastPhase = s.phase;
        } catch (IOException e) {
            close();                                      // saving is a bonus: never disturb the duel
        }
    }

    private void writeMinigame(Duel.State s, Duel.Result res, int index, Rules r, int me) throws IOException {
        if (r == null || res.start == -1) return;
        int def = 1 - res.attacker;
        line("{\"type\":\"minigame\",\"index\":" + index + ",\"size\":" + res.size
                + ",\"attacker\":" + q(s.names[res.attacker]) + ",\"attackerSymbol\":" + q(sym(res.symbol))
                + ",\"moveLimit\":" + res.n + ",\"worth\":" + res.points
                + ",\"position\":" + q(pieces(r, res.start)) + ",\"number\":" + r.number(res.start) + "}");
        int[][] moves = res.moveList();
        String[] times = res.times.isEmpty() ? new String[0] : res.times.split("\\.");
        String[] clocks = res.clocks.isEmpty() ? new String[0] : res.clocks.split("\\.");
        long pos = res.start;
        int attackerMoves = 0;
        for (int i = 0; i < moves.length; i++) {
            int turn = r.turn(pos);
            boolean attacker = turn == res.symbol;
            int mover = attacker ? res.attacker : def;
            long chosen = -1, best = Long.MIN_VALUE;
            int bestCount = 0, legal = 0;
            for (long m : r.moves(pos)) {
                legal++;
                int[] mv = r.moveBetween(pos, m);
                if (mv[0] == moves[i][0] && mv[1] == moves[i][1]) chosen = m;
                long k = Humanlike.valueKey(r, m, turn);
                if (k > best) {
                    best = k;
                    bestCount = 0;
                }
                if (k == best) bestCount++;
            }
            if (chosen == -1) break;                      // shouldn't happen: the referee only accepts legal moves
            if (attacker) attackerMoves++;
            line("{\"type\":\"move\",\"index\":" + index + ",\"move\":" + (i + 1)
                    + ",\"before\":" + q(pieces(r, pos)) + ",\"from\":" + q(r.sq(moves[i][0])) + ",\"to\":" + q(r.sq(moves[i][1]))
                    + ",\"role\":" + q(attacker ? "attacker" : "defender") + ",\"player\":" + q(s.names[mover])
                    + ",\"symbol\":" + q(sym(turn)) + ",\"thisComputer\":" + (mover == me)
                    + ",\"thinkMs\":" + (i < times.length ? times[i] : "null")
                    + ",\"clockLeftMs\":" + (i < clocks.length ? clocks[i] : "null")
                    + ",\"movesLeft\":" + (res.n - attackerMoves)
                    + ",\"engineVisible\":" + (!attacker && s.defEngine)
                    + ",\"value\":" + q(valueText(Humanlike.valueKey(r, chosen, turn))) + ",\"bestValue\":" + q(valueText(best))
                    + ",\"bestMoves\":" + bestCount + ",\"legalMoves\":" + legal + "}");
            pos = chosen;
        }
        line("{\"type\":\"result\",\"index\":" + index + ",\"attacker\":" + q(s.names[res.attacker])
                + ",\"attackerWon\":" + res.attackerWon + ",\"reason\":" + q(res.reason) + "}");
    }

    private void start(Duel.State s, int me) throws IOException {
        close();
        String when = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        String name = when + "_" + safe(s.names[0]) + "-vs-" + safe(s.names[1]) + ".jsonl";
        out = new OutputStreamWriter(new FileOutputStream(new File(dir, name), true), StandardCharsets.UTF_8);
        lastResults = s.results.size();
        line("{\"type\":\"match\",\"started\":" + q(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ").format(new Date()))
                + ",\"host\":" + q(s.names[0]) + ",\"guest\":" + q(s.names[1]) + ",\"thisComputer\":" + q(me == 0 ? "host" : "guest")
                + ",\"protocol\":" + q(Duel.PROTOCOL) + ",\"list\":" + q(s.list) + ",\"points\":" + q(s.points)
                + ",\"timeSec\":[" + s.baseSec[0] + "," + s.baseSec[1] + "],\"incSec\":[" + s.incSec[0] + "," + s.incSec[1]
                + "],\"penalty\":[" + s.penalty[0] + "," + s.penalty[1] + "],\"defenderEngine\":" + s.defEngine
                + ",\"playedToEnd\":" + s.toEnd + ",\"noMoveLimit\":" + s.noLimit + ",\"skipOneSafeMove\":" + s.noForced + "}");
    }

    void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignored) {
                // nothing more to do
            }
        }
        out = null;
    }

    private void line(String json) throws IOException {
        out.write(json);
        out.write('\n');
        out.flush();
    }

    static String valueText(long key) {
        if (key == 1000) return "win now (three in a row)";
        if (key > 0) return "win " + ((1000 - key) + 1) / 2;
        if (key == 0) return "draw";
        return "loss " + (key + 1000) / 2;
    }

    private static String pieces(Rules r, long pos) {
        int[] p = r.pieces(pos);
        StringBuilder sb = new StringBuilder("X:");
        for (int i = 0; i < r.p; i++) sb.append(' ').append(r.sq(p[i]));
        sb.append(" O:");
        for (int i = r.p; i < 2 * r.p; i++) sb.append(' ').append(r.sq(p[i]));
        sb.append(' ').append(sym(r.turn(pos))).append(" to move");
        return sb.toString();
    }

    private static String sym(int s) {
        return s == 0 ? "X" : "O";
    }

    private static String safe(String name) {
        String t = name == null ? "" : name.replaceAll("[^A-Za-z0-9_-]", "");
        return t.isEmpty() ? "player" : t.length() > 20 ? t.substring(0, 20) : t;
    }

    static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : (s == null ? "" : s).toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }
}
