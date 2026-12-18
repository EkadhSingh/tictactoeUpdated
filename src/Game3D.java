import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Three (or four) in a Row: the 4x4x4 and 3x3x3 cube games and the flat 7x7 game.
 *
 * On your turn you move one of your pieces one cell left/right, forward/back or up/down into an empty cell.
 * You win when 3 pieces of ONE of your colours are in a line, in any of the 13 directions: straight, diagonally
 * across a face, or corner-to-corner through the cube. If the player to move has no legal move, the game is a draw.
 *
 *  - 4x4x4: four colours, 8 pieces each. Red + Blue play against Green + Yellow.
 *  - 3x3x3: X against O, 5 pieces each, with a fixed brick in the centre cell that nothing can enter
 *    (so the 13 lines through the centre can never be completed).
 *  - 7x7: a flat board, X against O, 14 pieces each; you need FOUR in a row (across, down or diagonally).
 *
 * Cells are numbered x + n*y + n*n*z (z is always 0 on a flat board), so each colour fits in one 64-bit long.
 * x is the column (A, B, ...), y the row (1, 2, ...) and z the layer (1 = bottom).
 */
public class Game3D {

    /** Everything that differs between the cube games: size, colours, blocked cells, lines and the start. */
    public static final class Variant {
        public final String name;
        /** Width and height of the board. */
        public final int n;
        /** Number of layers: n for a cube, 1 for a flat board. */
        public final int depth;
        /** How many in a row win. */
        public final int lineLength;
        public final int cells;
        public final int numColors;
        public final int colorsPerPlayer;
        public final String[] colorNames;
        public final String[] playerNames;
        /** Cells no piece can ever enter (the 3x3x3 brick). */
        public final long blocked;
        /** All winning lines that can still be completed (lines through a blocked cell are left out). */
        public final long[] lineMask;
        final int[][] linesThrough;
        /** For each cell, its orthogonal neighbours that are not blocked. */
        final long[] neighbors;
        final long[][] zobrist;
        final long sideKey;
        final long[] startBoards;

        /**
         * @param layers start layout, top layer first; in each layer rows from back to front, columns left to right.
         *               symbols[i] (either case) is a piece of colour i, '#' is a blocked cell, '.' is empty.
         */
        Variant(String name, int n, int depth, int lineLength, String symbols, int colorsPerPlayer,
                String[] colorNames, String[] playerNames, String[][] layers, long seed) {
            this.name = name;
            this.n = n;
            this.depth = depth;
            this.lineLength = lineLength;
            this.cells = n * n * depth;
            this.numColors = symbols.length();
            this.colorsPerPlayer = colorsPerPlayer;
            this.colorNames = colorNames;
            this.playerNames = playerNames;

            startBoards = new long[numColors];
            long blockedCells = 0;
            for (int layer = 0; layer < depth; layer++) {
                for (int row = 0; row < n; row++) {
                    for (int col = 0; col < n; col++) {
                        char ch = layers[layer][row].charAt(col);
                        int c = cell(col, n - 1 - row, depth - 1 - layer);
                        if (ch == '#') blockedCells |= 1L << c;
                        int color = symbols.toUpperCase().indexOf(Character.toUpperCase(ch));
                        if (color >= 0) startBoards[color] |= 1L << c;
                    }
                }
            }
            blocked = blockedCells;

            List<Long> lines = new ArrayList<>();
            for (int c = 0; c < cells; c++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            // count each direction once: first non-zero component positive
                            if (dx < 0 || (dx == 0 && dy < 0) || (dx == 0 && dy == 0 && dz <= 0)) continue;
                            int last = lineLength - 1;
                            int x2 = cx(c) + last * dx, y2 = cy(c) + last * dy, z2 = cz(c) + last * dz;
                            if (x2 < 0 || x2 >= n || y2 < 0 || y2 >= n || z2 < 0 || z2 >= depth) continue;
                            long mask = 0;
                            for (int k = 0; k < lineLength; k++) mask |= 1L << cell(cx(c) + k * dx, cy(c) + k * dy, cz(c) + k * dz);
                            if ((mask & blocked) == 0) lines.add(mask);
                        }
                    }
                }
            }
            lineMask = new long[lines.size()];
            for (int i = 0; i < lineMask.length; i++) lineMask[i] = lines.get(i);
            linesThrough = new int[cells][];
            neighbors = new long[cells];
            for (int c = 0; c < cells; c++) {
                List<Integer> through = new ArrayList<>();
                for (int i = 0; i < lineMask.length; i++) if ((lineMask[i] >>> c & 1) != 0) through.add(i);
                linesThrough[c] = through.stream().mapToInt(Integer::intValue).toArray();
                int x = cx(c), y = cy(c), z = cz(c);
                long nb = 0;
                if (x > 0) nb |= 1L << cell(x - 1, y, z);
                if (x < n - 1) nb |= 1L << cell(x + 1, y, z);
                if (y > 0) nb |= 1L << cell(x, y - 1, z);
                if (y < n - 1) nb |= 1L << cell(x, y + 1, z);
                if (z > 0) nb |= 1L << cell(x, y, z - 1);
                if (z < depth - 1) nb |= 1L << cell(x, y, z + 1);
                neighbors[c] = nb & ~blocked;
            }
            Random r = new Random(seed);
            zobrist = new long[numColors][cells];
            for (int col = 0; col < numColors; col++) for (int c = 0; c < cells; c++) zobrist[col][c] = r.nextLong();
            sideKey = r.nextLong();
        }

        public int cell(int x, int y, int z) {
            return x + n * y + n * n * z;
        }

        public int cx(int c) {
            return c % n;
        }

        public int cy(int c) {
            return (c / n) % n;
        }

        public int cz(int c) {
            return c / (n * n);
        }

        /** e.g. "B3\u00b72" = column B, row 3, layer 2 (just "B3" on a flat board). */
        public String cellName(int c) {
            String square = "" + (char) ('A' + cx(c)) + (cy(c) + 1);
            return depth == 1 ? square : square + "\u00b7" + (cz(c) + 1);
        }

        public String moveText(int m) {
            return colorNames[moveColor(m)] + " " + cellName(moveFrom(m)) + " to " + cellName(moveTo(m));
        }

        public int playerOf(int color) {
            return color / colorsPerPlayer;
        }

        public boolean isBlocked(int c) {
            return (blocked >>> c & 1) != 0;
        }
    }

    /**
     * 4x4x4 start: three 2x2 rods through the middle of the cube, one between each pair of opposite faces
     * (every cell with at least two coordinates in the middle two rows): 32 cells, 8 of each colour.
     * R = red cube, B = blue sphere, G = green spiky ball, Y = yellow tetrahedron.
     *
     * The pattern is fully symmetric: reflections of the cube swap Red with Blue and Green with Yellow, swap the
     * two players (Red with Green, Blue with Yellow), or both, so no colour is better placed than another.
     * Nobody starts with three in a row, 40 of the 60 touching pairs belong to opposite players, and a deep search
     * finds no forced win for either side. (The plain 3D checkerboard pattern lets the first player win in 2 moves.)
     */
    public static final Variant CUBE4 = new Variant("4x4x4", 4, 4, 3, "RBGY", 2,
            new String[]{"Red", "Blue", "Green", "Yellow"}, new String[]{"Red + Blue", "Green + Yellow"},
            new String[][]{
                    {"....", ".GY.", ".RB.", "...."},   // layer 4 (top)
                    {".BR.", "BGYR", "YRBG", ".YG."},   // layer 3
                    {".GY.", "GBRY", "RYGB", ".RB."},   // layer 2
                    {"....", ".BR.", ".YG.", "...."},   // layer 1 (bottom)
            }, 20261201L);

    /**
     * 3x3x3 start: 5 X and 5 O, with a brick (#) in the very centre. Reflecting the cube so that rows and layers
     * swap places turns every X into an O, so neither side is better placed.
     * Chosen by search: no line or immediate threat at the start, a deep search (21 moves) finds no forced win for
     * either side, and computer-vs-computer games are lively and evenly split. (With 6 or 7 pieces each, every
     * symmetric layout either has a quick forced win or locks up into repetition.)
     */
    public static final Variant CUBE3 = new Variant("3x3x3", 3, 3, 3, "XO", 1,
            new String[]{"X", "O"}, new String[]{"X", "O"},
            new String[][]{
                    {"...", "o..", "x.."},   // layer 3 (top)
                    {"x..", ".#.", "oox"},   // layer 2, brick in the centre
                    {"o..", "xxo", "..."},   // layer 1 (bottom)
            }, 20261202L);

    /**
     * 7x7 flat board, four in a row wins. Rows 7, 5, 3 and 1 are full and alternate X and O; rows 6, 4 and 2 are
     * empty. Flipping the board top to bottom swaps every X with an O, so neither side is better placed.
     */
    public static final Variant GRID7 = new Variant("7x7", 7, 1, 4, "XO", 1,
            new String[]{"X", "O"}, new String[]{"X", "O"},
            new String[][]{{
                    "xoxoxox",   // row 7 (top)
                    ".......",
                    "oxoxoxo",
                    ".......",
                    "xoxoxox",
                    ".......",
                    "oxoxoxo",   // row 1 (bottom)
            }}, 20261203L);

    // ---------- Moves: from | to << 6 | colour << 12 ----------
    public static int encode(int from, int to, int color) {
        return from | (to << 6) | (color << 12);
    }

    public static int moveFrom(int m) {
        return m & 63;
    }

    public static int moveTo(int m) {
        return (m >> 6) & 63;
    }

    public static int moveColor(int m) {
        return (m >> 12) & 3;
    }

    // ---------- Position ----------
    public final Variant v;
    public final long[] bb;
    public int turn;   // 0 = first player (Red + Blue, or X) to move, 1 = second player
    public long hash;

    private Game3D(Variant v) {
        this.v = v;
        this.bb = new long[v.numColors];
    }

    public static Game3D start(Variant v) {
        Game3D g = new Game3D(v);
        System.arraycopy(v.startBoards, 0, g.bb, 0, v.numColors);
        g.turn = 0;
        g.hash = g.computeHash();
        return g;
    }

    /** The 4x4x4 starting position. */
    public static Game3D start() {
        return start(CUBE4);
    }

    public Game3D copy() {
        Game3D g = new Game3D(v);
        System.arraycopy(bb, 0, g.bb, 0, bb.length);
        g.turn = turn;
        g.hash = hash;
        return g;
    }

    long computeHash() {
        long h = turn == 1 ? v.sideKey : 0;
        for (int col = 0; col < bb.length; col++) {
            long b = bb[col];
            while (b != 0) {
                h ^= v.zobrist[col][Long.numberOfTrailingZeros(b)];
                b &= b - 1;
            }
        }
        return h;
    }

    /** Cells holding a piece (not counting blocked cells). */
    public long occupied() {
        long o = 0;
        for (long b : bb) o |= b;
        return o;
    }

    /** Colour on the cell, or -1 if empty or blocked. */
    public int colorAt(int c) {
        for (int col = 0; col < bb.length; col++) if ((bb[col] >>> c & 1) != 0) return col;
        return -1;
    }

    /** Fills out[] with the legal moves for the side to move and returns how many. out needs room for 96. */
    public int generateMoves(int[] out) {
        long occ = occupied();
        int n = 0;
        int cpp = v.colorsPerPlayer;
        for (int col = turn * cpp; col < turn * cpp + cpp; col++) {
            long b = bb[col];
            while (b != 0) {
                int f = Long.numberOfTrailingZeros(b);
                b &= b - 1;
                long t = v.neighbors[f] & ~occ;
                while (t != 0) {
                    out[n++] = encode(f, Long.numberOfTrailingZeros(t), col);
                    t &= t - 1;
                }
            }
        }
        return n;
    }

    public int[] legalMoves() {
        int[] buf = new int[96];
        return Arrays.copyOf(buf, generateMoves(buf));
    }

    public void make(int m) {
        int col = moveColor(m), f = moveFrom(m), t = moveTo(m);
        bb[col] ^= (1L << f) | (1L << t);
        hash ^= v.zobrist[col][f] ^ v.zobrist[col][t] ^ v.sideKey;
        turn ^= 1;
    }

    public void unmake(int m) {
        make(m); // the same XORs undo it
    }

    /** Would this move give its colour three in a row? */
    public boolean completesLine(int m) {
        int col = moveColor(m), t = moveTo(m);
        long b = (bb[col] & ~(1L << moveFrom(m))) | (1L << t);
        for (int li : v.linesThrough[t]) {
            if ((b & v.lineMask[li]) == v.lineMask[li]) return true;
        }
        return false;
    }

    /** Cells that are part of a completed same-colour line. */
    public long completedLines() {
        long result = 0;
        for (long b : bb) {
            for (long L : v.lineMask) if ((b & L) == L) result |= L;
        }
        return result;
    }

    /** -1 while the game is on or drawn; otherwise the winning player (0 = first player, 1 = second). */
    public int winner() {
        for (int col = 0; col < bb.length; col++) {
            for (long L : v.lineMask) if ((bb[col] & L) == L) return v.playerOf(col);
        }
        return -1;                                    // (no legal move is a draw, not a win for anyone)
    }

    // =====================================================================
    // Solver: iterative-deepening alpha-beta search with a transposition table
    // =====================================================================

    public static class Solver {
        public static final int WIN = 100000;
        public static final int MATE = WIN - 1000;
        static final int INF = WIN + 1;
        static final int TT_BITS = 20, TT_SIZE = 1 << TT_BITS, TT_MASK = TT_SIZE - 1;
        static final byte EXACT = 0, LOWER = 1, UPPER = 2;
        static final int MAX_PLY = 64;

        final long[] ttKey = new long[TT_SIZE];
        final int[] ttScore = new int[TT_SIZE];
        final int[] ttMove = new int[TT_SIZE];
        final byte[] ttDepth = new byte[TT_SIZE];
        final byte[] ttFlag = new byte[TT_SIZE];
        final int[][] killers = new int[MAX_PLY][2];
        final int[] history = new int[4 * 64 * 64];
        final int[][] moveBuf = new int[MAX_PLY][96];
        final int[][] keyBuf = new int[MAX_PLY][96];
        final long[] pathHashes = new long[MAX_PLY + 1];
        long[] gameHistory = new long[0];

        volatile boolean stop;
        long deadline;
        long nodes;
        boolean aborted;
        Game3D pos;

        /** One completed depth of search. Scores are from the point of view of the side to move. */
        public static class Result {
            public int depth;
            public int[] moves;     // best first
            public int[] scores;    // exact for every move when searched with allScores, else only the first is exact
            public boolean allScores;
            public List<Integer> pv = new ArrayList<>();
            public long nodes;
            public long timeMs;

            public int bestMove() {
                return moves.length == 0 ? -1 : moves[0];
            }

            public int bestScore() {
                return scores.length == 0 ? 0 : scores[0];   // no legal move: a draw
            }
        }

        /** Asks a running search to stop as soon as possible (safe to call from another thread). */
        public void stop() {
            stop = true;
        }

        /** Positions already seen in the game, so the search treats repeating them as a draw. */
        public void setGameHistory(long[] hashes) {
            gameHistory = hashes.clone();
        }

        /**
         * Searches deeper and deeper until the time runs out or maxDepth is reached.
         * allScores = true gives every root move an exact score (for analysis); false is faster (for playing).
         * onDepth, if given, is called after each completed depth.
         */
        public Result search(Game3D root, long timeMs, int maxDepth, boolean allScores, Consumer<Result> onDepth) {
            long startTime = System.nanoTime();
            pos = root.copy();
            stop = false;
            aborted = false;
            nodes = 0;
            deadline = startTime + timeMs * 1_000_000L;
            for (int[] k : killers) Arrays.fill(k, 0);
            Arrays.fill(history, 0);

            int[] rootMoves = pos.legalMoves();
            Result last = null;
            if (rootMoves.length == 0) {
                last = new Result();
                last.moves = new int[0];
                last.scores = new int[0];
                return last;
            }
            int[] scores = new int[rootMoves.length];
            for (int depth = 1; depth <= Math.min(maxDepth, MAX_PLY - 2); depth++) {
                int alpha = -INF;
                int[] newScores = new int[rootMoves.length];
                pathHashes[0] = pos.hash;
                for (int i = 0; i < rootMoves.length; i++) {
                    int m = rootMoves[i];
                    int s;
                    if (pos.completesLine(m)) {
                        s = WIN - 1;
                    } else {
                        pos.make(m);
                        s = allScores ? -negamax(depth - 1, -INF, INF, 1) : -negamax(depth - 1, -INF, -alpha, 1);
                        pos.unmake(m);
                    }
                    if (aborted) break;
                    newScores[i] = s;
                    if (s > alpha) alpha = s;
                }
                if (aborted) break;
                // Sort root moves by score, best first (stable, so earlier order breaks ties)
                Integer[] order = new Integer[rootMoves.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
                final int[] ns = newScores;
                Arrays.sort(order, (a, b) -> Integer.compare(ns[b], ns[a]));
                int[] sortedMoves = new int[rootMoves.length];
                for (int i = 0; i < order.length; i++) {
                    sortedMoves[i] = rootMoves[order[i]];
                    scores[i] = newScores[order[i]];
                }
                rootMoves = sortedMoves;

                Result r = new Result();
                r.depth = depth;
                r.moves = rootMoves.clone();
                r.scores = scores.clone();
                r.allScores = allScores;
                r.pv = principalVariation(rootMoves[0], depth + 4);
                r.nodes = nodes;
                r.timeMs = (System.nanoTime() - startTime) / 1_000_000L;
                last = r;
                if (onDepth != null) onDepth.accept(r);
                // A forced result is final: the first depth that finds a forced win finds the fastest one,
                // and if even the best move loses, searching deeper can't help. For analysis keep going until
                // every move's result is forced, so the other moves get accurate scores too.
                if (allScores ? allForced(scores) : Math.abs(scores[0]) >= MATE) break;
                if (System.nanoTime() > deadline) break;
            }
            if (last == null) {
                // Not even depth 1 finished: return the moves unsorted so the caller still has something legal
                last = new Result();
                last.moves = rootMoves.clone();
                last.scores = new int[rootMoves.length];
            }
            return last;
        }

        private static boolean allForced(int[] scores) {
            for (int s : scores) if (Math.abs(s) < MATE) return false;
            return true;
        }

        private int negamax(int depth, int alpha, int beta, int ply) {
            if ((++nodes & 2047) == 0 && (stop || System.nanoTime() > deadline)) aborted = true;
            if (aborted) return 0;

            long h = pos.hash;
            for (int i = ply - 2; i >= 0; i -= 2) if (pathHashes[i] == h) return 0; // repetition: draw
            for (long g : gameHistory) if (g == h) return 0;
            pathHashes[ply] = h;

            int[] moves = moveBuf[ply];
            int n = pos.generateMoves(moves);
            if (n == 0) return 0;                                 // no legal move: a draw
            for (int i = 0; i < n; i++) {
                if (pos.completesLine(moves[i])) return WIN - ply - 1; // wins on this move
            }
            if (depth <= 0 || ply >= MAX_PLY - 1) return evaluate(pos);

            int idx = (int) (h & TT_MASK);
            int ttm = 0;
            if (ttKey[idx] == h) {
                ttm = ttMove[idx];
                if (ttDepth[idx] >= depth) {
                    int s = fromTT(ttScore[idx], ply);
                    byte f = ttFlag[idx];
                    if (f == EXACT || (f == LOWER && s >= beta) || (f == UPPER && s <= alpha)) return s;
                }
            }

            // Move ordering: table move, killer moves, then history
            int[] keys = keyBuf[ply];
            for (int i = 0; i < n; i++) {
                int m = moves[i];
                keys[i] = m == ttm ? 1 << 30 : m == killers[ply][0] ? 1 << 29 : m == killers[ply][1] ? 1 << 28 : history[m];
            }
            for (int i = 1; i < n; i++) { // insertion sort, descending
                int m = moves[i], k = keys[i], j = i - 1;
                while (j >= 0 && keys[j] < k) {
                    moves[j + 1] = moves[j];
                    keys[j + 1] = keys[j];
                    j--;
                }
                moves[j + 1] = m;
                keys[j + 1] = k;
            }

            int origAlpha = alpha, best = -INF, bestMove = 0;
            for (int i = 0; i < n; i++) {
                int m = moves[i];
                pos.make(m);
                int s = -negamax(depth - 1, -beta, -alpha, ply + 1);
                pos.unmake(m);
                if (aborted) return 0;
                if (s > best) {
                    best = s;
                    bestMove = m;
                }
                if (s > alpha) alpha = s;
                if (alpha >= beta) {
                    if (killers[ply][0] != m) {
                        killers[ply][1] = killers[ply][0];
                        killers[ply][0] = m;
                    }
                    history[m] += depth * depth;
                    break;
                }
            }
            ttKey[idx] = h;
            ttScore[idx] = toTT(best, ply);
            ttMove[idx] = bestMove;
            ttDepth[idx] = (byte) depth;
            ttFlag[idx] = best <= origAlpha ? UPPER : best >= beta ? LOWER : EXACT;
            return best;
        }

        private static int toTT(int s, int ply) {
            return s >= MATE ? s + ply : s <= -MATE ? s - ply : s;
        }

        private static int fromTT(int s, int ply) {
            return s >= MATE ? s - ply : s <= -MATE ? s + ply : s;
        }

        /**
         * Heuristic score for the side to move. For every winning line with no other pieces in it:
         * one short of a full line with the last cell empty is a threat (worth much more if another piece of that
         * colour can step into the gap next move); fewer pieces in an open line are a smaller plus.
         */
        static int evaluate(Game3D p) {
            long occ = p.occupied();
            int total = 0;
            for (int col = 0; col < p.bb.length; col++) {
                long b = p.bb[col];
                long others = occ & ~b;
                int s = 0;
                for (long L : p.v.lineMask) {
                    if ((L & others) != 0) continue;
                    long mine = b & L;
                    if (mine == 0) continue;
                    int count = Long.bitCount(mine);
                    if (count == p.v.lineLength - 1) {
                        int empty = Long.numberOfTrailingZeros(L & ~b);
                        s += (p.v.neighbors[empty] & b & ~L) != 0 ? 40 : 10;
                    } else {
                        s += count == 1 ? (p.v.lineLength == 3 ? 2 : 1) : 4;
                    }
                }
                total += p.v.playerOf(col) == p.turn ? s : -s;
            }
            return total;
        }

        /** Best line found, following the transposition table after the first move. */
        private List<Integer> principalVariation(int first, int maxLength) {
            List<Integer> line = new ArrayList<>();
            Game3D p = pos.copy();
            int m = first;
            List<Long> seen = new ArrayList<>();
            while (m != 0 && line.size() < maxLength) {
                boolean legal = false;
                for (int lm : p.legalMoves()) if (lm == m) legal = true;
                if (!legal) break;
                line.add(m);
                boolean wins = p.completesLine(m);
                p.make(m);
                if (wins || seen.contains(p.hash)) break;
                seen.add(p.hash);
                int idx = (int) (p.hash & TT_MASK);
                m = ttKey[idx] == p.hash ? ttMove[idx] : 0;
            }
            return line;
        }
    }
}
