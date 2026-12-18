import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text files for exporting and importing: puzzles, analyzer states, 4x4 games, duel minigames and whole duel matches.
 * The files are meant to be readable as they are, and the game can read them back (Import). The format:
 *
 *   Three in a Row export
 *   Type: puzzle | analyzer | game | duel minigame | duel match
 *   Board: 4x4 | 5x5
 *   Pieces: X: A4 B4 C4 D4   O: A3 B3 C3 D3      (as shown on screen)
 *   To move: X                                   (as shown; if the parity disagrees, X and O are swapped underneath)
 *   Saved: start only | whole history | whole move tree
 *   (other "Key: value" lines are for reading and are kept but not needed)
 *   Moves:
 *   1. X A4-A3
 *   2. O B1-B2
 *     ( 2. O C1-C2        "(" starts a different move from the same position, indented one level (2 spaces)
 *       3. X D4-D3
 *   3. X B4-A4 *          "*" marks the position that was on screen
 *   Wrong tries:          (puzzles only)
 *   Before move 1: X B4-B3 (loses), X C1-C2 (draw)
 *
 * A duel match file holds its overall lines, then one block per minigame starting with a line "Minigame N ...",
 * each with its own Board, Pieces, To move and Moves.
 */
final class Exports {
    static final String MAGIC = "Three in a Row export";

    /** A move in a tree: parent is the index of the move it follows (-1 = from the start position). */
    static final class Move {
        final int parent, from, to;
        boolean current;

        Move(int parent, int from, int to) {
            this.parent = parent;
            this.from = from;
            this.to = to;
        }
    }

    /** A wrong move tried in a puzzle, before move number `before` (1 = before the first move). */
    static final class WrongTry {
        final int before, from, to;
        final String verdict;

        WrongTry(int before, int from, int to, String verdict) {
            this.before = before;
            this.from = from;
            this.to = to;
            this.verdict = verdict;
        }
    }

    /** One exported item; a duel match also has one Doc per minigame. */
    static final class Doc {
        String type = "";
        String heading = "";                    // "Minigame 3 of 10 ..." for minigames inside a match
        int size = 4;
        int[] pieces;                           // as shown: p squares for X, then p for O (null if none)
        int toMove = -1;                        // as shown: 0 = X, 1 = O
        boolean startOnly;
        final Map<String, String> fields = new LinkedHashMap<>();
        final List<Move> moves = new ArrayList<>();
        final List<WrongTry> wrong = new ArrayList<>();
        final List<Doc> minigames = new ArrayList<>();

        /** Index of the move marked with *, or the last move of the main line, or -1 (the start). */
        int currentMove() {
            for (int i = 0; i < moves.size(); i++) if (moves.get(i).current) return i;
            int last = -1;
            for (int i = 0; i < moves.size(); i++) if (moves.get(i).parent == last) last = i;
            return last;
        }
    }

    // ---------------------------------------------------------------- writing

    static String header(String type, int size) {
        return MAGIC + "\nType: " + type + "\nBoard: " + size + "x" + size + "\n";
    }

    /** Pieces and side to move as shown on screen (toMove: 0 = X, 1 = O, as shown). */
    static String position(Rules r, long shown, int toMove) {
        int[] p = r.pieces(shown);
        StringBuilder sb = new StringBuilder("Pieces: X:");
        for (int i = 0; i < r.p; i++) sb.append(' ').append(r.sq(p[i]));
        sb.append("   O:");
        for (int i = r.p; i < 2 * r.p; i++) sb.append(' ').append(r.sq(p[i]));
        return sb.append("\nTo move: ").append(toMove == 0 ? "X" : "O").append('\n').toString();
    }

    /** One line of the Moves section. level = how many variations deep; ply counts from 1. */
    static String moveLine(Rules r, int level, boolean branchStart, int ply, int side, int from, int to, boolean current) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < level; i++) sb.append("  ");
        if (branchStart) sb.append("( ");
        sb.append(ply).append(". ").append(side == 0 ? "X" : "O").append(' ').append(r.sq(from)).append('-').append(r.sq(to));
        if (current) sb.append(" *");
        return sb.append('\n').toString();
    }

    // ---------------------------------------------------------------- reading

    private static final Pattern MOVE = Pattern.compile("^( *)(\\(\\s*)?(\\d+)\\.\\s+([XO])\\s+([A-Ea-e][1-5])\\s*-\\s*([A-Ea-e][1-5])\\s*(\\*)?\\s*$");
    private static final Pattern WRONG_LINE = Pattern.compile("^Before move (\\d+):(.*)$");
    private static final Pattern WRONG_ITEM = Pattern.compile("([XO])\\s+([A-Ea-e][1-5])\\s*-\\s*([A-Ea-e][1-5])\\s*(\\(([^)]*)\\))?");

    /** Reads an export. Throws IllegalArgumentException with a readable message if it isn't one. */
    static Doc parse(String text) {
        String[] lines = text.replace("\r", "").split("\n");
        int i = 0;
        while (i < lines.length && lines[i].trim().isEmpty()) i++;
        if (i >= lines.length || !lines[i].trim().equals(MAGIC)) {
            throw new IllegalArgumentException("This isn't a Three in a Row export (the first line should be \"" + MAGIC + "\").");
        }
        Doc top = new Doc();
        Doc cur = top;
        String section = "";
        List<Integer> tip = new ArrayList<>();
        for (i++; i < lines.length; i++) {
            String line = lines[i];
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("Minigame ") && "duel match".equals(top.type)) {
                cur = new Doc();
                cur.type = "duel minigame";
                cur.heading = t;
                top.minigames.add(cur);
                section = "";
                tip.clear();
                continue;
            }
            if (t.equals("Moves:") || t.startsWith("Moves (")) {
                section = "moves";
                tip.clear();
                continue;
            }
            if (t.equals("Wrong tries:")) {
                section = "wrong";
                continue;
            }
            if (section.equals("moves")) {
                Matcher m = MOVE.matcher(line);
                if (m.matches()) {
                    int level = m.group(1).length() / 2;
                    boolean branch = m.group(2) != null;
                    int parent;
                    if (branch) {
                        if (level == 0 || tip.size() < level) throw new IllegalArgumentException("Line \"" + t + "\": a variation without a move before it.");
                        parent = cur.moves.get(tip.get(level - 1)).parent;
                    } else {
                        if (level > 0 && tip.size() <= level) throw new IllegalArgumentException("Line \"" + t + "\" is indented but doesn't start with \"(\".");
                        parent = tip.size() > level ? tip.get(level) : -1;
                    }
                    Move mv = new Move(parent, square(m.group(5), cur.size), square(m.group(6), cur.size));
                    mv.current = m.group(7) != null;
                    cur.moves.add(mv);
                    while (tip.size() > level + 1) tip.remove(tip.size() - 1);
                    if (tip.size() == level) tip.add(cur.moves.size() - 1);
                    else tip.set(level, cur.moves.size() - 1);
                    continue;
                }
                section = "";                             // not a move: back to "Key: value" lines
            }
            if (section.equals("wrong")) {
                Matcher w = WRONG_LINE.matcher(t);
                if (w.matches()) {
                    int before = Integer.parseInt(w.group(1));
                    Matcher item = WRONG_ITEM.matcher(w.group(2));
                    while (item.find()) {
                        cur.wrong.add(new WrongTry(before, square(item.group(2), cur.size), square(item.group(3), cur.size),
                                item.group(5) == null ? "" : item.group(5)));
                    }
                    continue;
                }
                section = "";
            }
            int colon = t.indexOf(':');
            if (colon <= 0) continue;                     // a comment or a line for reading only
            String key = t.substring(0, colon).trim().toLowerCase(Locale.ROOT), val = t.substring(colon + 1).trim();
            switch (key) {
                case "type":
                    cur.type = val.toLowerCase(Locale.ROOT);
                    break;
                case "board":
                    if (val.startsWith("5")) cur.size = 5;
                    else if (val.startsWith("4")) cur.size = 4;
                    else throw new IllegalArgumentException("Unknown board \"" + val + "\".");
                    if (cur == top) for (Doc d : top.minigames) d.size = cur.size;
                    break;
                case "pieces":
                    cur.pieces = pieces(val, cur.size);
                    break;
                case "to move":
                    if (val.toUpperCase(Locale.ROOT).startsWith("X")) cur.toMove = 0;
                    else if (val.toUpperCase(Locale.ROOT).startsWith("O")) cur.toMove = 1;
                    else throw new IllegalArgumentException("\"To move\" should be X or O.");
                    break;
                case "saved":
                    cur.startOnly = val.toLowerCase(Locale.ROOT).startsWith("start");
                    cur.fields.put("saved", val);
                    break;
                default:
                    cur.fields.put(key, val);
            }
        }
        if (top.type.isEmpty()) throw new IllegalArgumentException("The file doesn't say what it is (no \"Type:\" line).");
        return top;
    }

    private static int square(String s, int n) {
        int col = Character.toUpperCase(s.charAt(0)) - 'A', row = s.charAt(1) - '1';
        if (col < 0 || col >= n || row < 0 || row >= n) throw new IllegalArgumentException("\"" + s + "\" isn't a square on a " + n + "x" + n + " board.");
        return (n - 1 - row) * n + col + 1;
    }

    /** "X: A4 B4 C4 D4   O: A3 B3 C3 D3" -> squares, X's first. */
    private static int[] pieces(String val, int n) {
        String u = val.toUpperCase(Locale.ROOT);
        int xi = u.indexOf("X:"), oi = u.indexOf("O:");
        if (xi < 0 || oi < 0) throw new IllegalArgumentException("\"Pieces\" should look like \"X: A4 B4 ...   O: A3 ...\".");
        List<Integer> out = new ArrayList<>();
        for (String part : new String[]{u.substring(xi + 2, oi > xi ? oi : u.length()), u.substring(oi + 2, xi > oi ? xi : u.length())}) {
            for (String tok : part.trim().split("[\\s,]+")) if (!tok.isEmpty()) out.add(square(tok, n));
        }
        int split = 0;
        for (String tok : u.substring(xi + 2, oi > xi ? oi : u.length()).trim().split("[\\s,]+")) if (!tok.isEmpty()) split++;
        int[] a = new int[out.size()];
        for (int k = 0; k < a.length; k++) a[k] = out.get(k);
        if (split * 2 != a.length) throw new IllegalArgumentException("X and O need the same number of pieces.");
        return a;
    }
}
