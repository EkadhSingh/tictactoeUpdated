import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.UnsupportedEncodingException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Puzzle Duel: two players on two devices take turns attacking and defending 4x4 puzzles.
 *
 * Minigame: a random position where the side to move wins in n moves. The attacker plays the winning side
 * (X or O, whichever they drew for that minigame) and the defender the losing side; the defender also sees the engine.
 * Each player has their own chess clock (time + increment), reset at the start of every minigame.
 * The attacker scores a point by completing the win within n of their own moves, or if the defender's clock
 * runs out. The defender holds (no point for anyone) if the attacker's clock runs out, or as soon as the attacker
 * plays a move after which they can no longer force a win within the moves they have left.
 *
 * Who plays X and who plays O is drawn at random at the start of every minigame (except that in an 11-move
 * minigame the attacker always plays X, because only X has 11-move puzzles).
 *
 * Penalty (optional, agreed by both): a player's penalty is added to every puzzle length they attack, so a stronger
 * player can give a weaker one a head start. Lengths are capped at MAX_N.
 *
 * Between minigames (agreed setting): a timer only, or one or both players press Next and then the timer runs.
 * The same timer runs before the first puzzle. After the last minigame the match ends straight away.
 *
 * Match: each number in the difficulty list is played twice, once with each player attacking. Who attacks first is
 * drawn at random when the match starts; after that the players strictly alternate.
 * Most points wins; equal points is a draw. The match ends early once the player behind can no longer catch up.
 *
 * The hosting device is the referee: it runs the Match (puzzles, clocks, move checking) and sends the whole
 * State to the other device after every change. The other device only sends what its player does.
 */
public class Duel {
    public static final String PROTOCOL = "PUZZLEDUEL2";   // bumped whenever the messages change
    public static final int TCP_PORT = 47474;
    public static final int DISCOVERY_PORT = 47475;
    /** What happens between minigames (an agreed setting). Then an n-second timer runs (0 to MAX_GAP_SEC). */
    public static final int GAP_TIMER = 0, GAP_ONE_NEXT = 1, GAP_BOTH_NEXT = 2;
    public static final String[] GAP_NAMES = {"Timer only", "One player presses Next, then timer",
            "Both players press Next, then timer"};
    public static final int MAX_GAP_SEC = 60;
    /**
     * Longest puzzle allowed. Every length has puzzles for both X and O, except 11, which only X has
     * (16 positions); in an 11-move minigame the attacker therefore always plays X.
     */
    public static final int MAX_N = 11;
    public static final String DEFAULT_LIST = "1, 1, 2, 2, 3, 3, 3";
    /** Largest penalty a player can be given (moves added to each puzzle they attack). */
    public static final int MAX_PENALTY = 10;
    /**
     * How symbols are shown (agreed; purely visual, the game is unchanged): as drawn, or each player always shown
     * with the same symbol for the whole match (the host as X, or the host as O).
     */
    public static final int LOOK_DRAWN = 0, LOOK_HOST_X = 1, LOOK_HOST_O = 2;
    /** Most points one minigame can be worth. */
    public static final int MAX_POINTS = 99;

    public static final String LOBBY = "LOBBY", COUNTDOWN = "COUNTDOWN", PLAY = "PLAY", RESULT = "RESULT", OVER = "OVER";

    // =====================================================================
    // State: everything both screens need, sent as one line of text
    // =====================================================================

    /** One finished minigame. */
    public static class Result {
        public int attacker, n;
        /** The attacker's pieces in that minigame: 0 = X, 1 = O. */
        public int symbol;
        /** The puzzle's starting board and every move played, as "from-to" pairs separated by dots. */
        public int start = -1;
        public String moves = "";
        /** What a win as attacker was worth in this minigame. */
        public int points = 1;

        /** The player who lost this minigame (the attacker if they failed, otherwise the defender). */
        public int loser() {
            return attackerWon ? 1 - attacker : attacker;
        }

        /** The moves as {from, to} pairs. */
        public int[][] moveList() {
            if (moves == null || moves.isEmpty()) return new int[0][];
            String[] parts = moves.split("\\.");
            int[][] out = new int[parts.length][];
            for (int i = 0; i < parts.length; i++) {
                String[] ft = parts[i].split("-");
                out[i] = new int[]{Integer.parseInt(ft[0]), Integer.parseInt(ft[1])};
            }
            return out;
        }
        public boolean attackerWon;
        public String reason;
    }

    public static class State {
        public String phase = LOBBY;
        public String[] names = {"Host", ""};
        public boolean guestConnected;
        /** Which player plays X in the current minigame (0 = host, 1 = guest); drawn at random every minigame. */
        public int xPlayer;
        public int[] baseSec = {30, 30};
        public int[] incSec = {0, 0};
        /** Between minigames: GAP_TIMER, GAP_ONE_NEXT or GAP_BOTH_NEXT, then a gapSec-second timer. */
        public int gapMode = GAP_ONE_NEXT;
        public int gapSec = 3;
        /** Who has pressed Next since the last minigame ended. */
        public boolean[] next = new boolean[2];
        /** Moves added to every puzzle length a player attacks (agreed by both; 0 = no penalty). */
        public int[] penalty = {0, 0};
        public String list = DEFAULT_LIST;
        /**
         * Points per entry of the length list (both minigames of an entry are worth the same), comma-separated.
         * Empty means every minigame is worth 1 point.
         */
        public String points = "";
        /**
         * Play every puzzle to the end: a minigame ends only on a win, time running out or the attacker running out
         * of moves, not as soon as the attacker can no longer force the win.
         */
        public boolean toEnd;
        /** The defender sees the engine's verdict on every move. */
        public boolean defEngine = true;
        /** LOOK_DRAWN, LOOK_HOST_X or LOOK_HOST_O: which symbol each player is shown with (display only). */
        public int look = LOOK_DRAWN;
        public boolean[] agreed = new boolean[2];
        public int[] scores = new int[2];
        /** Current minigame (0-based) and how many minigames the match has. */
        public int index = -1, total;
        public int attacker = -1, n, board = -1, movesLeft;
        /** The list's length for the current minigame, before the attacker's penalty was added. */
        public int baseN;
        /** What winning the current minigame as attacker is worth. */
        public int worth = 1;
        public long[] clockMs = new long[2];
        /** Whose clock is running, or -1. */
        public int running = -1;
        public long countdownMs;
        public int lastFrom = -1, lastTo = -1;
        public String message = "";
        public List<Result> results = new ArrayList<>();
        /** When the match is over: 0 or 1 = that player won, 2 = draw. */
        public int winner = -1;

        /** 0 = X, 1 = O. */
        public int symbolOf(int player) {
            return player == xPlayer ? 0 : 1;
        }

        public int playerOfSymbol(int symbol) {
            return symbol == 0 ? xPlayer : 1 - xPlayer;
        }

        public int defender() {
            return 1 - attacker;
        }

        /** The symbol a player is always shown with under a fixed look (0 = X, 1 = O). */
        public int fixedSymbol(int player) {
            return (look == LOOK_HOST_X) == (player == 0) ? 0 : 1;
        }

        /** The symbol a player is shown with in the current minigame (0 = X, 1 = O). Display only. */
        public int shownSymbol(int player) {
            return look == LOOK_DRAWN ? symbolOf(player) : fixedSymbol(player);
        }

        /** True when this minigame is shown with X and O swapped (the real X player is shown as O). */
        public boolean swapped() {
            return look != LOOK_DRAWN && fixedSymbol(xPlayer) != 0;
        }

        /** The same for a finished minigame, from who attacked and with which real symbol. */
        public boolean swapped(Result r) {
            return look != LOOK_DRAWN && fixedSymbol(r.attacker) != r.symbol;
        }

        public String encode() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("phase", phase);
            m.put("n0", names[0]);
            m.put("n1", names[1]);
            m.put("gc", guestConnected ? "1" : "0");
            m.put("xp", "" + xPlayer);
            m.put("b0", "" + baseSec[0]);
            m.put("b1", "" + baseSec[1]);
            m.put("i0", "" + incSec[0]);
            m.put("i1", "" + incSec[1]);
            m.put("p0", "" + penalty[0]);
            m.put("p1", "" + penalty[1]);
            m.put("gm", "" + gapMode);
            m.put("gs", "" + gapSec);
            m.put("x0", next[0] ? "1" : "0");
            m.put("x1", next[1] ? "1" : "0");
            m.put("list", list);
            m.put("pts", points);
            m.put("end", toEnd ? "1" : "0");
            m.put("eng", defEngine ? "1" : "0");
            m.put("look", "" + look);
            m.put("worth", "" + worth);
            m.put("a0", agreed[0] ? "1" : "0");
            m.put("a1", agreed[1] ? "1" : "0");
            m.put("s0", "" + scores[0]);
            m.put("s1", "" + scores[1]);
            m.put("idx", "" + index);
            m.put("tot", "" + total);
            m.put("att", "" + attacker);
            m.put("n", "" + n);
            m.put("bn", "" + baseN);
            m.put("board", "" + board);
            m.put("left", "" + movesLeft);
            m.put("c0", "" + clockMs[0]);
            m.put("c1", "" + clockMs[1]);
            m.put("run", "" + running);
            m.put("cd", "" + countdownMs);
            m.put("lf", "" + lastFrom);
            m.put("lt", "" + lastTo);
            m.put("msg", message);
            StringBuilder res = new StringBuilder();
            for (Result r : results) {
                if (res.length() > 0) res.append(';');
                res.append(r.attacker).append(',').append(r.n).append(',').append(r.attackerWon ? 1 : 0).append(',')
                        .append(r.symbol).append(',').append(r.start).append(',').append(r.moves).append(',')
                        .append(r.points).append(',').append(enc(r.reason));
            }
            m.put("res", res.toString());
            m.put("win", "" + winner);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : m.entrySet()) {
                if (sb.length() > 0) sb.append('&');
                sb.append(e.getKey()).append('=').append(enc(e.getValue()));
            }
            return sb.toString();
        }

        public static State decode(String text) {
            Map<String, String> m = new HashMap<>();
            for (String part : text.split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0) m.put(part.substring(0, eq), dec(part.substring(eq + 1)));
            }
            State s = new State();
            s.phase = m.getOrDefault("phase", LOBBY);
            s.names[0] = m.getOrDefault("n0", "");
            s.names[1] = m.getOrDefault("n1", "");
            s.guestConnected = "1".equals(m.get("gc"));
            s.xPlayer = num(m, "xp");
            s.baseSec[0] = num(m, "b0");
            s.baseSec[1] = num(m, "b1");
            s.incSec[0] = num(m, "i0");
            s.incSec[1] = num(m, "i1");
            s.penalty[0] = num(m, "p0");
            s.penalty[1] = num(m, "p1");
            s.gapMode = num(m, "gm");
            s.gapSec = num(m, "gs");
            s.next[0] = "1".equals(m.get("x0"));
            s.next[1] = "1".equals(m.get("x1"));
            s.list = m.getOrDefault("list", "");
            s.points = m.getOrDefault("pts", "");
            s.toEnd = "1".equals(m.get("end"));
            s.defEngine = !"0".equals(m.get("eng"));
            s.look = num(m, "look");
            s.worth = m.containsKey("worth") ? num(m, "worth") : 1;
            s.agreed[0] = "1".equals(m.get("a0"));
            s.agreed[1] = "1".equals(m.get("a1"));
            s.scores[0] = num(m, "s0");
            s.scores[1] = num(m, "s1");
            s.index = num(m, "idx");
            s.total = num(m, "tot");
            s.attacker = num(m, "att");
            s.n = num(m, "n");
            s.baseN = num(m, "bn");
            s.board = num(m, "board");
            s.movesLeft = num(m, "left");
            s.clockMs[0] = Long.parseLong(m.getOrDefault("c0", "0"));
            s.clockMs[1] = Long.parseLong(m.getOrDefault("c1", "0"));
            s.running = num(m, "run");
            s.countdownMs = Long.parseLong(m.getOrDefault("cd", "0"));
            s.lastFrom = num(m, "lf");
            s.lastTo = num(m, "lt");
            s.message = m.getOrDefault("msg", "");
            String res = m.getOrDefault("res", "");
            if (!res.isEmpty()) {
                for (String r : res.split(";")) {
                    String[] f = r.split(",", 8);
                    Result x = new Result();
                    x.attacker = Integer.parseInt(f[0]);
                    x.n = Integer.parseInt(f[1]);
                    x.attackerWon = "1".equals(f[2]);
                    x.symbol = f.length > 3 ? Integer.parseInt(f[3]) : 0;
                    x.start = f.length > 4 ? Integer.parseInt(f[4]) : -1;
                    x.moves = f.length > 5 ? f[5] : "";
                    x.points = f.length > 6 ? Integer.parseInt(f[6]) : 1;
                    x.reason = f.length > 7 ? dec(f[7]) : "";
                    s.results.add(x);
                }
            }
            s.winner = num(m, "win");
            return s;
        }

        private static int num(Map<String, String> m, String key) {
            String v = m.get(key);
            return v == null || v.isEmpty() ? 0 : Integer.parseInt(v);
        }
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String dec(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Puzzle length for an attacker with this penalty: the listed length plus the penalty, at most MAX_N. */
    public static int attackLength(int listed, int penalty) {
        return Math.min(MAX_N, listed + penalty);
    }

    /** Names travel inside tab-separated messages, so keep them short and free of control characters. */
    public static String cleanName(String name) {
        String s = name == null ? "" : name.replaceAll("[\\t\\r\\n]", " ").trim();
        if (s.length() > 20) s = s.substring(0, 20);
        return s;
    }

    /**
     * Reads a difficulty list: whole numbers separated by commas, e.g. "1, 1, 2, 2, 3, 3, 3" (spaces optional).
     * Digits run together ("1122333") are not accepted. Every number must be between 1 and MAX_N.
     */
    public static int[] parseList(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) throw new IllegalArgumentException("Enter at least one number, e.g. 1, 1, 2, 2, 3, 3, 3.");
        if (!t.matches("[0-9]+(\\s*,\\s*[0-9]+)*")) {
            throw new IllegalArgumentException("Separate the numbers with commas, e.g. 1, 1, 2, 2, 3, 3, 3.");
        }
        List<Integer> out = new ArrayList<>();
        for (String tok : t.split("\\s*,\\s*")) {
            int v = tok.length() > 2 ? 0 : Integer.parseInt(tok);
            if (v < 1 || v > MAX_N) {
                throw new IllegalArgumentException("Each number must be from 1 to " + MAX_N
                        + ", with a comma between numbers, e.g. 1, 1, 2, 2, 3, 3, 3.");
            }
            out.add(v);
        }
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /**
     * Reads the points list: one whole number (0 to MAX_POINTS) per entry of the length list, separated by commas.
     * Empty means 1 point each. With count &lt; 0 only the format is checked, not that the counts match.
     */
    public static int[] parsePoints(String text, int count) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) {
            int[] ones = new int[Math.max(count, 0)];
            Arrays.fill(ones, 1);
            return ones;
        }
        if (!t.matches("[0-9]+(\\s*,\\s*[0-9]+)*")) {
            throw new IllegalArgumentException("Separate the points with commas, e.g. 1, 1, 2, 2, 3, 3, 3 (or leave it empty for 1 each).");
        }
        String[] toks = t.split("\\s*,\\s*");
        int[] a = new int[toks.length];
        for (int i = 0; i < toks.length; i++) {
            int v = toks[i].length() > 2 ? -1 : Integer.parseInt(toks[i]);
            if (v < 0 || v > MAX_POINTS) throw new IllegalArgumentException("Each points value must be from 0 to " + MAX_POINTS + ".");
            a[i] = v;
        }
        if (count >= 0 && a.length != count) {
            throw new IllegalArgumentException("Give one points value per puzzle length: the length list has " + count
                    + (count == 1 ? " entry" : " entries") + ", the points list has " + a.length + ".");
        }
        return a;
    }

    /** Why these settings can't start a match, or null if they can. */
    public static String startProblem(State s) {
        try {
            parsePoints(s.points, parseList(s.list).length);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    // =====================================================================
    // Match: the referee, run on the hosting device
    // =====================================================================

    public static class Match {
        final Boards boards;
        final Random rnd;
        public final State s = new State();
        private final List<int[]> plan = new ArrayList<>();      // {attacker, n} per minigame
        private final Map<Integer, int[]> puzzleCache = new HashMap<>();
        private final Set<Integer> used = new HashSet<>();
        private int puzzleStart = -1;
        private final StringBuilder moveLog = new StringBuilder();
        private long lastTick;

        public Match(Boards boards, String hostName, Random rnd) {
            this.boards = boards;
            this.rnd = rnd;
            s.names[0] = cleanName(hostName).isEmpty() ? "Host" : cleanName(hostName);
        }

        public void guestJoined(String name) {
            s.names[1] = cleanName(name).isEmpty() ? "Guest" : cleanName(name);
            s.guestConnected = true;
            toLobby(s.names[1] + " joined.");
        }

        public void guestLeft() {
            boolean wasPlaying = !LOBBY.equals(s.phase);
            String who = s.names[1];
            s.guestConnected = false;
            s.names[1] = "";
            toLobby(wasPlaying ? who + " left, so the match was stopped." : who + " left.");
        }

        private void toLobby(String message) {
            s.phase = LOBBY;
            s.agreed[0] = s.agreed[1] = false;
            s.running = -1;
            s.message = message;
        }

        /** Applies one action from a player. Returns null if it was accepted, or a short reason why not. */
        public String handle(int player, String[] msg, long now) {
            switch (msg[0]) {
                case "SET":
                    return set(player, msg.length > 1 ? msg[1] : "", msg.length > 2 ? msg[2] : "");
                case "AGREE":
                    if (!LOBBY.equals(s.phase)) return "The match has already started.";
                    if (!s.guestConnected) return "Wait for the other player to join.";
                    boolean agree = msg.length < 2 || !"0".equals(msg[1]);
                    if (agree && startProblem(s) != null) return startProblem(s);
                    s.agreed[player] = agree;
                    s.message = s.names[player] + (s.agreed[player] ? " agreed to these settings." : " is not ready.");
                    if (s.agreed[0] && s.agreed[1]) start(now);
                    return null;
                case "MOVE":
                    try {
                        return move(player, Integer.parseInt(msg[1]), Integer.parseInt(msg[2]), now);
                    } catch (RuntimeException e) {
                        return "Bad move message.";
                    }
                case "NAME": {
                    // A player's own name: the one setting that doesn't need the other player's agreement
                    String name = cleanName(msg.length > 1 ? msg[1] : "");
                    if (name.isEmpty()) return "Enter a name.";
                    if (!LOBBY.equals(s.phase)) return "Names can only be changed before the match.";
                    if (player == 1 && !s.guestConnected) return null;
                    if (!name.equals(s.names[player])) {
                        s.message = s.names[player] + " is now called " + name + ".";
                        s.names[player] = name;
                    }
                    return null;
                }
                case "NEXT": {
                    // "Move on" after a minigame: one press or both presses, depending on the agreed setting
                    if (!RESULT.equals(s.phase)) return null;
                    s.next[player] = true;
                    boolean go = s.gapMode == GAP_ONE_NEXT || (s.next[0] && s.next[1]);
                    if (go) nextMinigame();
                    return null;
                }
                case "LOBBY":
                    if (!OVER.equals(s.phase)) return "The match is still going.";
                    toLobby(s.names[player] + " wants a rematch: agree to the settings to start.");
                    return null;
                default:
                    return "Unknown action.";
            }
        }

        private String settingsKey() {
            return s.baseSec[0] + "/" + s.baseSec[1] + "/" + s.incSec[0] + "/" + s.incSec[1] + "/"
                    + s.penalty[0] + "/" + s.penalty[1] + "/" + s.gapMode + "/" + s.gapSec + "/" + s.list + "/" + s.points + "/"
                    + s.toEnd + "/" + s.defEngine + "/" + s.look;
        }

        private String set(int player, String key, String value) {
            if (!LOBBY.equals(s.phase)) return "Settings can only be changed before the match.";
            String before = settingsKey();
            try {
                switch (key) {
                    case "base0":
                    case "base1": {
                        int v = Integer.parseInt(value.trim());
                        if (v < 1 || v > 3600) return "Time must be 1 to 3600 seconds.";
                        s.baseSec[key.charAt(4) - '0'] = v;
                        break;
                    }
                    case "inc0":
                    case "inc1": {
                        int v = Integer.parseInt(value.trim());
                        if (v < 0 || v > 600) return "Increment must be 0 to 600 seconds.";
                        s.incSec[key.charAt(3) - '0'] = v;
                        break;
                    }
                    case "pen0":
                    case "pen1": {
                        int v = Integer.parseInt(value.trim());
                        if (v < 0 || v > MAX_PENALTY) return "Penalty must be 0 to " + MAX_PENALTY + ".";
                        s.penalty[key.charAt(3) - '0'] = v;
                        break;
                    }
                    case "gapmode": {
                        int v = Integer.parseInt(value.trim());
                        if (v < GAP_TIMER || v > GAP_BOTH_NEXT) return "Unknown choice for between minigames.";
                        s.gapMode = v;
                        break;
                    }
                    case "gapsec": {
                        int v = Integer.parseInt(value.trim());   // whole seconds only
                        if (v < 0 || v > MAX_GAP_SEC) return "The timer between minigames must be 0 to " + MAX_GAP_SEC + " seconds.";
                        s.gapSec = v;
                        break;
                    }
                    case "list":
                        parseList(value);
                        s.list = value.trim();
                        break;
                    case "points":
                        parsePoints(value, -1);                   // the count is checked when agreeing
                        s.points = value.trim();
                        break;
                    case "toend":
                        s.toEnd = "1".equals(value.trim());
                        break;
                    case "engine":
                        s.defEngine = "1".equals(value.trim());
                        break;
                    case "look": {
                        int v = Integer.parseInt(value.trim());
                        if (v < LOOK_DRAWN || v > LOOK_HOST_O) return "Unknown choice for how symbols are shown.";
                        s.look = v;
                        break;
                    }
                    default:
                        return "Unknown setting.";
                }
            } catch (NumberFormatException e) {
                return "Enter a whole number.";
            } catch (IllegalArgumentException e) {
                return e.getMessage();
            }
            if (settingsKey().equals(before)) return null;   // nothing actually changed
            s.agreed[0] = s.agreed[1] = false;   // any change must be agreed again
            s.message = s.names[player] + " changed the settings.";
            return null;
        }

        void start(long now) {
            int[] list = parseList(s.list);
            int[] pts = parsePoints(s.points, list.length);
            plan.clear();
            int first = rnd.nextInt(2);                   // who attacks first: random, then strict alternation
            for (int i = 0; i < list.length; i++) {
                plan.add(new int[]{first, list[i], pts[i]});
                plan.add(new int[]{1 - first, list[i], pts[i]});
            }
            s.total = plan.size();
            s.scores[0] = s.scores[1] = 0;
            s.results.clear();
            s.winner = -1;
            used.clear();
            s.index = -1;
            s.message = "";
            lastTick = now;
            nextMinigame();
        }

        private void nextMinigame() {
            s.index++;
            if (s.index >= s.total || decided()) {
                finish();
                return;
            }
            int[] p = plan.get(s.index);
            s.attacker = p[0];
            s.baseN = p[1];
            s.worth = p[2];
            s.n = attackLength(p[1], s.penalty[s.attacker]);   // the attacker's penalty makes their puzzle longer
            s.xPlayer = rnd.nextInt(2);                   // X and O are drawn at random for every minigame
            if (puzzles(s.n, s.symbolOf(s.attacker)).length == 0) {
                s.xPlayer = s.attacker;                   // only X has 11-move puzzles: the attacker gets X
            }
            s.board = pickPuzzle(s.n, s.symbolOf(s.attacker));
            puzzleStart = s.board;
            moveLog.setLength(0);
            s.movesLeft = s.n;
            s.clockMs[0] = s.baseSec[0] * 1000L;
            s.clockMs[1] = s.baseSec[1] * 1000L;
            s.running = -1;
            s.lastFrom = s.lastTo = -1;
            s.next[0] = s.next[1] = false;
            // The agreed n-second timer before the puzzle starts (the previous result stays in s.message meanwhile)
            s.countdownMs = s.gapSec * 1000L;
            if (s.countdownMs <= 0) {
                s.countdownMs = 0;
                s.phase = PLAY;
                s.running = s.attacker;
            } else {
                s.phase = COUNTDOWN;
            }
        }

        /** decided(), checked just after the current minigame ended (so it no longer counts as remaining). */
        private boolean remainingDecided() {
            s.index++;
            boolean d = decided();
            s.index--;
            return d;
        }

        /** True when the player behind can no longer win or draw, counting every minigame they still attack. */
        boolean decided() {
            int[] remaining = new int[2];
            for (int i = s.index; i < plan.size(); i++) remaining[plan.get(i)[0]] += plan.get(i)[2];   // points still to play for
            return s.scores[0] > s.scores[1] + remaining[1] || s.scores[1] > s.scores[0] + remaining[0];
        }

        private void finish() {
            s.phase = OVER;
            s.running = -1;
            s.index = Math.min(s.index, s.total);
            s.winner = s.scores[0] > s.scores[1] ? 0 : s.scores[1] > s.scores[0] ? 1 : 2;
            String last = s.message.isEmpty() ? "" : s.message + " ";
            s.message = last + (s.winner == 2 ? "The match is a draw, " + s.scores[0] + "\u2013" + s.scores[1] + "."
                    : s.names[s.winner] + " wins the match " + s.scores[s.winner] + "\u2013" + s.scores[1 - s.winner] + "!");
        }

        /** Random position where the given side is to move and wins in exactly n of its own moves. */
        int pickPuzzle(int n, int symbol) {
            int[] list = puzzles(n, symbol);
            if (list.length == 0) throw new IllegalStateException("No puzzles of length " + n);
            for (int tries = 0; tries < 50; tries++) {
                int b = list[rnd.nextInt(list.length)];
                if (used.add(b)) return b;
            }
            return list[rnd.nextInt(list.length)];
        }

        int[] puzzles(int n, int symbol) {
            int key = n * 2 + symbol;
            int[] cached = puzzleCache.get(key);
            if (cached != null) return cached;
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < 900900; i++) {
                if (boards.getDistance(i) == 2 * n - 1 && boards.getTurn(i) == symbol && boards.getResult(i) == symbol + 1) {
                    found.add(i);
                }
            }
            int[] a = new int[found.size()];
            for (int i = 0; i < a.length; i++) a[i] = found.get(i);
            puzzleCache.put(key, a);
            return a;
        }

        /** Advances clocks and countdowns. Call often (the screen does it 10 times a second). */
        public void tick(long now) {
            long dt = Math.max(0, now - lastTick);
            lastTick = now;
            switch (s.phase) {
                case COUNTDOWN:
                    s.countdownMs -= dt;
                    if (s.countdownMs <= 0) {
                        s.countdownMs = 0;
                        s.phase = PLAY;
                        s.running = s.attacker;
                    }
                    break;
                case PLAY:
                    s.clockMs[s.running] -= dt;
                    if (s.clockMs[s.running] <= 0) {
                        s.clockMs[s.running] = 0;
                        if (s.running == s.attacker) {
                            endMinigame(false, s.names[s.attacker] + " ran out of time.");
                        } else {
                            endMinigame(true, s.names[s.defender()] + " ran out of time.");
                        }
                    }
                    break;
                default:
                    break;
            }
        }

        private String move(int player, int from, int to, long now) {
            if (!PLAY.equals(s.phase)) return "Wait for the puzzle to start.";
            tick(now);                                   // charge the clock up to this moment first
            if (!PLAY.equals(s.phase)) return "Time ran out.";
            int turnSymbol = boards.getTurn(s.board);
            if (s.playerOfSymbol(turnSymbol) != player) return "It's not your move.";
            int next = -1;
            for (int b : boards.findPossibleMoves(s.board)) {
                int[] mv = boards.moveBetween(s.board, b);
                if (mv != null && mv[0] == from && mv[1] == to) next = b;
            }
            if (next == -1) return "That move isn't legal.";

            s.board = next;
            s.lastFrom = from;
            s.lastTo = to;
            if (moveLog.length() > 0) moveLog.append('.');
            moveLog.append(from).append('-').append(to);
            s.clockMs[player] += s.incSec[player] * 1000L;
            int attSym = s.symbolOf(s.attacker), defSym = 1 - attSym;
            int lines = boards.threeInRowStatus(next);
            boolean stuck = boards.findPossibleMoves(next).length == 0;

            if (player == s.attacker) {
                s.movesLeft--;
                if ((lines & (attSym + 1)) != 0) {
                    endMinigame(true, s.names[s.attacker] + " got three in a row.");
                } else if (stuck) {
                    // No legal moves is a draw, so the attacker hasn't won
                    endMinigame(false, s.names[s.defender()] + " has no legal moves: the game is a draw, so the puzzle isn't solved.");
                } else if (s.toEnd) {
                    // Played to the end: only a win, the clock or running out of moves ends it
                    if (s.movesLeft <= 0) endMinigame(false, s.names[s.attacker] + " ran out of moves.");
                    else s.running = s.defender();
                } else {
                    // The attacker must still be able to force the win within the moves they have left
                    int result = boards.getResult(next), plies = boards.getDistance(next);
                    if (result != attSym + 1 || (plies + 1) / 2 > s.movesLeft) {
                        String why = result != attSym + 1 ? "that move threw the win away" : "the win can no longer be forced in "
                                + s.movesLeft + (s.movesLeft == 1 ? " move" : " moves");
                        endMinigame(false, s.names[s.attacker] + " played " + GameGUI.sq(from) + "-" + GameGUI.sq(to) + ": " + why + ".");
                    } else {
                        s.running = s.defender();
                    }
                }
            } else {
                if ((lines & (defSym + 1)) != 0) {
                    endMinigame(false, s.names[s.defender()] + " got three in a row.");
                } else if (stuck) {
                    endMinigame(false, s.names[s.attacker] + " has no legal moves: the game is a draw, so the puzzle isn't solved.");
                } else {
                    s.running = s.attacker;
                }
            }
            return null;
        }

        private void endMinigame(boolean attackerWon, String reason) {
            Result r = new Result();
            r.attacker = s.attacker;
            r.symbol = s.symbolOf(s.attacker);
            r.start = puzzleStart;
            r.moves = moveLog.toString();
            r.n = s.n;
            r.points = s.worth;
            r.attackerWon = attackerWon;
            r.reason = reason;
            s.results.add(r);
            if (attackerWon) s.scores[s.attacker] += s.worth;
            s.running = -1;
            s.message = (attackerWon ? s.names[s.attacker] + (s.worth == 1 ? " scores! " : " scores " + s.worth + "! ")
                    : s.names[s.defender()] + " defended. ") + reason;
            s.next[0] = s.next[1] = false;
            if (s.index + 1 >= s.total || remainingDecided()) {
                s.index++;
                finish();                                 // last minigame, or the match is decided: straight to the result
            } else if (s.gapMode == GAP_TIMER) {
                nextMinigame();                           // timer only: the countdown to the next puzzle starts now
            } else {
                s.phase = RESULT;                         // wait for one or both players to press Next
            }
        }
    }

    // =====================================================================
    // Networking: one TCP connection, one line per message
    // =====================================================================

    /** A line-based connection. Lines arrive on a background thread. */
    public static class Connection implements Closeable {
        final Socket socket;
        private final BufferedReader in;
        private final PrintWriter out;
        private volatile boolean closed;

        public Connection(Socket socket) throws IOException {
            this.socket = socket;
            socket.setTcpNoDelay(true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
        }

        public static Connection connect(String host, int port, int timeoutMs) throws IOException {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return new Connection(s);
        }

        /** Starts reading. onLine gets each line; onClose runs once when the connection ends. */
        public void start(Consumer<String> onLine, Runnable onClose) {
            Thread t = new Thread(() -> {
                try {
                    String line;
                    while ((line = in.readLine()) != null) onLine.accept(line);
                } catch (IOException ignored) {
                    // connection lost
                } finally {
                    close();
                    onClose.run();
                }
            }, "Puzzle Duel connection");
            t.setDaemon(true);
            t.start();
        }

        public synchronized void send(String line) {
            if (closed) return;
            out.println(line);
            out.flush();
        }

        public boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            closed = true;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Listens for the other player. Tries the default port and the next few if it is taken. */
    public static class Server implements Closeable {
        final ServerSocket socket;

        private Server(ServerSocket socket) {
            this.socket = socket;
        }

        public static Server open() throws IOException {
            IOException last = null;
            for (int port = TCP_PORT; port < TCP_PORT + 10; port++) {
                try {
                    return new Server(new ServerSocket(port));
                } catch (IOException e) {
                    last = e;
                }
            }
            throw last;
        }

        public int port() {
            return socket.getLocalPort();
        }

        public void acceptLoop(Consumer<Socket> onSocket) {
            Thread t = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        onSocket.accept(socket.accept());
                    } catch (IOException e) {
                        return;
                    }
                }
            }, "Puzzle Duel server");
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    // ---------- Finding games on the same network (UDP broadcast) ----------

    /** Answers "is anyone hosting?" broadcasts so players on the same network can find this game. */
    public static class DiscoveryResponder implements Closeable {
        private DatagramSocket socket;
        private volatile String name;
        private final int tcpPort;

        public DiscoveryResponder(String name, int tcpPort) {
            this.name = name;
            this.tcpPort = tcpPort;
            try {
                socket = new DatagramSocket(null);
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(DISCOVERY_PORT));
            } catch (IOException e) {
                socket = null;   // discovery unavailable; joining by address still works
                return;
            }
            Thread t = new Thread(this::loop, "Puzzle Duel discovery");
            t.setDaemon(true);
            t.start();
        }

        public boolean isRunning() {
            return socket != null;
        }

        public void setName(String name) {
            this.name = name;
        }

        private void loop() {
            byte[] buf = new byte[512];
            while (socket != null && !socket.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    String msg = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                    if (msg.equals(PROTOCOL + "?")) {
                        byte[] reply = (PROTOCOL + "!\t" + name + "\t" + tcpPort).getBytes(StandardCharsets.UTF_8);
                        socket.send(new DatagramPacket(reply, reply.length, p.getAddress(), p.getPort()));
                    }
                } catch (IOException e) {
                    return;
                }
            }
        }

        @Override
        public void close() {
            if (socket != null) socket.close();
        }
    }

    /** A game found on the network. */
    public static class Found {
        public final String name, host;
        public final int port;

        Found(String name, String host, int port) {
            this.name = name;
            this.host = host;
            this.port = port;
        }

        @Override
        public String toString() {
            return name + "  (" + host + (port == TCP_PORT ? "" : ":" + port) + ")";
        }
    }

    /** Asks the local network who is hosting, waiting up to timeoutMs for answers. */
    public static List<Found> discover(int timeoutMs) {
        List<Found> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try (DatagramSocket ds = new DatagramSocket()) {
            ds.setBroadcast(true);
            ds.setSoTimeout(150);
            byte[] probe = (PROTOCOL + "?").getBytes(StandardCharsets.UTF_8);
            List<InetAddress> targets = new ArrayList<>();
            targets.add(InetAddress.getByName("255.255.255.255"));
            targets.add(InetAddress.getLoopbackAddress());
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia.getBroadcast() != null) targets.add(ia.getBroadcast());
                }
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            int round = 0;
            while (System.currentTimeMillis() < deadline) {
                if (round++ % 4 == 0) {   // send the question a few times in case one is lost
                    for (InetAddress a : targets) {
                        try {
                            ds.send(new DatagramPacket(probe, probe.length, a, DISCOVERY_PORT));
                        } catch (IOException ignored) {
                        }
                    }
                }
                try {
                    byte[] buf = new byte[512];
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    String[] f = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split("\t");
                    if (f.length == 3 && f[0].equals(PROTOCOL + "!")) {
                        String host = p.getAddress().getHostAddress();
                        int port = Integer.parseInt(f[2]);
                        if (p.getAddress().isLoopbackAddress()) host = "127.0.0.1";
                        if (seen.add(f[1] + "@" + port + "@" + (p.getAddress().isLoopbackAddress() ? "local" : host))) {
                            found.add(new Found(f[1], host, port));
                        }
                    }
                } catch (SocketTimeoutException ignored) {
                    // keep listening until the deadline
                }
            }
        } catch (IOException ignored) {
            // no network: nothing found
        }
        // The same game can answer on several addresses (loopback and LAN); keep one, preferring the LAN one
        Map<String, Found> byGame = new LinkedHashMap<>();
        for (Found f : found) {
            String key = f.name + "@" + f.port;
            Found old = byGame.get(key);
            if (old == null || old.host.equals("127.0.0.1")) byGame.put(key, f);
        }
        return new ArrayList<>(byGame.values());
    }

    /** This device's IPv4 addresses that another device could connect to. */
    public static List<String> localAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLinkLocalAddress()) out.add(a.getHostAddress());
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /** Clock text: m:ss, with tenths under 10 seconds. */
    public static String clockText(long ms) {
        if (ms < 0) ms = 0;
        if (ms < 10000) return String.format("0:%02d.%d", ms / 1000, (ms % 1000) / 100);
        long s = (ms + 999) / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}
