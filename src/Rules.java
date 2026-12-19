import java.io.*;
import java.util.*;
import java.util.function.DoubleConsumer;

/**
 * A board the puzzle and analysis screens can show: the 4x4 game (solved table in Boards) or the 5x5 game (the table
 * written by solver/solve.c). Positions are longs; squares are numbered 1..n*n from the top left, row by row.
 *
 * Rules (both sizes): move one of your pieces one square up, down, left or right into an empty square. Three in a
 * row (across, down or diagonally) wins. If the side to move has no legal move, the game is a draw. Whose turn it
 * is follows from the position: X is to move when the sum of (row + column) over all pieces is even.
 */
abstract class Rules {
    /** Board side and pieces per side. */
    final int n, p;
    /** Every line of three, as 1-based squares. */
    final int[][] lines;
    final String name;

    Rules(String name, int n, int p) {
        this.name = name;
        this.n = n;
        this.p = p;
        List<int[]> l = new ArrayList<>();
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < n; r++) for (int c = 0; c < n; c++) for (int[] d : dirs) {
            int r2 = r + 2 * d[0], c2 = c + 2 * d[1];
            if (r2 >= 0 && r2 < n && c2 >= 0 && c2 < n) l.add(new int[]{r * n + c + 1, (r + d[0]) * n + c + d[1] + 1, r2 * n + c2 + 1});
        }
        lines = l.toArray(new int[0][]);
    }

    int squares() {
        return n * n;
    }

    // ---- what each board provides ----
    abstract int turn(long pos);

    /** The 2p occupied squares: X's (ascending), then O's (ascending). */
    abstract int[] pieces(long pos);

    /** The position with these 2p squares: the first p for X, the rest for O. Throws if they don't make a position. */
    abstract long fromPieces(int[] squares);

    /** 0 = draw, 1 = X wins, 2 = O wins (with best play), 3 = impossible (both sides have three in a row). */
    abstract int result(long pos);

    /** Plies until the winner gets three in a row with best play (0 for draws and finished games). */
    abstract int distance(long pos);

    /** The number this position is stored under (4x4: board number; 5x5: number of its symmetry class). */
    abstract long number(long pos);

    /** The position stored under this number. Throws IllegalArgumentException if there isn't one. */
    abstract long fromNumber(long number);

    abstract long maxNumber();

    /** The starting position, or -1 if this board has none. */
    long start() {
        return -1;
    }

    /** Puzzle lengths offered (wins in this many moves), shortest first. */
    abstract int[] puzzleLengths();

    /**
     * First moves for the side to move that don't lose at once: after them the opponent can't make three in a row on
     * their next move. A move that wins straight away counts; so does one that draws or loses more slowly. Puzzles
     * with only one such move can be skipped (Puzzles screens and duels).
     */
    int safeFirstMoves(long pos) {
        int safe = 0;
        for (long c : moves(pos)) {
            if (lineStatus(c) != 0) {
                safe++;
                continue;
            }
            boolean losesAtOnce = false;
            for (long gc : moves(c)) {
                if (lineStatus(gc) != 0) {
                    losesAtOnce = true;
                    break;
                }
            }
            if (!losesAtOnce) safe++;
        }
        return safe;
    }

    /** How many stored puzzles of this length there are. */
    abstract long puzzleCount(int length);

    /** The k-th stored puzzle of this length. */
    abstract long puzzle(int length, long k);

    /** How many puzzles of this length have this side (0 = X, 1 = O) to move. */
    abstract long puzzleCount(int length, int side);

    /** A random puzzle of this length with this side to move (shown turned or mirrored at random where allowed). */
    abstract long randomPuzzle(int length, int side, Random rnd);

    /** The same position turned or mirrored at random, for variety (only where that keeps the turn). */
    long randomOrientation(long pos, Random rnd) {
        return pos;
    }

    // ---- built on the above ----
    /** The same pieces with X and O swapped (so the other side is to move: the parity doesn't change). */
    long swapColors(long pos) {
        int[] s = pieces(pos), t = new int[2 * p];
        System.arraycopy(s, p, t, 0, p);
        System.arraycopy(s, 0, t, p, p);
        return fromPieces(t);
    }

    /** 0 if an X is on the square, 1 if an O is, -1 if empty. */
    int ownerOf(long pos, int square) {
        int[] s = pieces(pos);
        for (int i = 0; i < 2 * p; i++) if (s[i] == square) return i < p ? 0 : 1;
        return -1;
    }

    /** Bit 1: X has three in a row; bit 2: O has. */
    int lineStatus(long pos) {
        boolean[] x = new boolean[squares() + 1], o = new boolean[squares() + 1];
        int[] s = pieces(pos);
        for (int i = 0; i < 2 * p; i++) (i < p ? x : o)[s[i]] = true;
        int status = 0;
        for (int[] l : lines) {
            if (x[l[0]] && x[l[1]] && x[l[2]]) status |= 1;
            if (o[l[0]] && o[l[1]] && o[l[2]]) status |= 2;
        }
        return status;
    }

    /** Squares next to this one (up, down, left, right). */
    int[] neighbours(int square) {
        int r = (square - 1) / n, c = (square - 1) % n;
        int[] out = new int[4];
        int k = 0;
        if (r > 0) out[k++] = square - n;
        if (c > 0) out[k++] = square - 1;
        if (r < n - 1) out[k++] = square + n;
        if (c < n - 1) out[k++] = square + 1;
        return Arrays.copyOf(out, k);
    }

    /** Every position the side to move can reach (empty if the game is over or it has no move). */
    long[] moves(long pos) {
        if (lineStatus(pos) != 0) return new long[0];
        int[] s = pieces(pos);
        boolean[] occ = new boolean[squares() + 1];
        for (int q : s) occ[q] = true;
        int mover = turn(pos);
        List<Long> out = new ArrayList<>();
        for (int i = mover * p; i < mover * p + p; i++) {
            for (int t : neighbours(s[i])) {
                if (occ[t]) continue;
                int[] s2 = s.clone();
                s2[i] = t;
                out.add(fromPieces(s2));
            }
        }
        long[] a = new long[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    long apply(long pos, int from, int to) {
        int[] s = pieces(pos);
        for (int i = 0; i < 2 * p; i++) if (s[i] == from) s[i] = to;
        return fromPieces(s);
    }

    /** {from, to} of the move from a to b. */
    int[] moveBetween(long a, long b) {
        Set<Integer> sa = new HashSet<>(), sb = new HashSet<>();
        for (int q : pieces(a)) sa.add(q);
        for (int q : pieces(b)) sb.add(q);
        int from = -1, to = -1;
        for (int q : sa) if (!sb.contains(q)) from = q;
        for (int q : sb) if (!sa.contains(q)) to = q;
        return new int[]{from, to};
    }

    /** Square label, e.g. "A4" (columns A.., rows counted from the bottom). */
    String sq(int square) {
        return "" + (char) ('A' + (square - 1) % n) + (n - (square - 1) / n);
    }

    /** "A4" or "a4", or a number 1..n*n; otherwise -1. */
    int parseSquare(String token) {
        token = token.trim().toUpperCase();
        if (token.length() == 2 && token.charAt(0) >= 'A' && token.charAt(0) < 'A' + n
                && token.charAt(1) >= '1' && token.charAt(1) < '1' + n) {
            int col = token.charAt(0) - 'A';
            int row = n - (token.charAt(1) - '0');
            return row * n + col + 1;
        }
        if (token.matches("\\d{1,2}")) {
            int v = Integer.parseInt(token);
            if (v >= 1 && v <= squares()) return v;
        }
        return -1;
    }

    /** Parses 2p squares (p for X, then p for O), as labels or numbers. "X" and "O" labels are ignored. */
    int[] parsePieces(String text) {
        List<Integer> sqs = new ArrayList<>();
        for (String token : text.toUpperCase().split("[^A-Z0-9]+")) {
            if (token.isEmpty() || token.equals("X") || token.equals("O")) continue;
            int s = parseSquare(token);
            char lastCol = (char) ('A' + n - 1);
            if (s == -1) throw new IllegalArgumentException("\"" + token + "\" is not a square. Use A1-" + lastCol + n + " or 1-" + squares() + ".");
            sqs.add(s);
        }
        if (sqs.size() != 2 * p) {
            throw new IllegalArgumentException("Enter exactly " + 2 * p + " squares (" + p + " for X, then " + p + " for O); found " + sqs.size() + ".");
        }
        if (new HashSet<>(sqs).size() != 2 * p) throw new IllegalArgumentException("Two pieces can't share a square.");
        int[] out = new int[2 * p];
        for (int i = 0; i < out.length; i++) out[i] = sqs.get(i);
        return out;
    }

    // =====================================================================
    // 4x4: the 900,900-position table in Boards
    // =====================================================================

    static final class Four extends Rules {
        final Boards b;
        private final long[] counts = new long[64];
        private final Map<Integer, int[]> lists = new HashMap<>();
        private final int[] lengths;

        Four(Boards b) {
            super("4x4", 4, 4);
            this.b = b;
            for (int i = 0; i < 900900; i++) {
                int d = b.getDistance(i), r = b.getResult(i);
                if (d % 2 == 1 && (r == 1 || r == 2) && b.getTurn(i) == r - 1) counts[(d + 1) / 2]++;
            }
            List<Integer> l = new ArrayList<>();
            for (int k = 1; k < counts.length; k++) if (counts[k] > 0) l.add(k);
            lengths = l.stream().mapToInt(Integer::intValue).toArray();
        }

        @Override
        int turn(long pos) {
            return b.getTurn((int) pos);
        }

        @Override
        int[] pieces(long pos) {
            int[] s = b.getPieces((int) pos);
            Arrays.sort(s, 0, 4);
            Arrays.sort(s, 4, 8);
            return s;
        }

        @Override
        long fromPieces(int[] squares) {
            if (squares.length != 8) throw new IllegalArgumentException("A 4x4 position has 8 pieces.");
            Set<Integer> seen = new HashSet<>();
            for (int s : squares) if (s < 1 || s > 16 || !seen.add(s)) throw new IllegalArgumentException("Bad squares.");
            return b.peiceSpotsToBoardNumber(squares);
        }

        @Override
        int result(long pos) {
            return b.getResult((int) pos);
        }

        @Override
        int distance(long pos) {
            return b.getDistance((int) pos);
        }

        @Override
        int lineStatus(long pos) {
            return b.threeInRowStatus((int) pos);
        }

        @Override
        long[] moves(long pos) {
            if (lineStatus(pos) != 0) return new long[0];          // someone has three in a row: the game is over
            int[] m = b.findPossibleMoves((int) pos);
            long[] a = new long[m.length];
            for (int i = 0; i < m.length; i++) a[i] = m[i];
            return a;
        }

        @Override
        long apply(long pos, int from, int to) {
            return b.applyMove((int) pos, from, to);
        }

        @Override
        int[] moveBetween(long a, long c) {
            return b.moveBetween((int) a, (int) c);
        }

        @Override
        long number(long pos) {
            return pos;
        }

        @Override
        long fromNumber(long number) {
            if (number < 0 || number >= 900900) throw new IllegalArgumentException("Enter a board number from 0 to 900899.");
            return number;
        }

        @Override
        long maxNumber() {
            return 900899;
        }

        @Override
        long start() {
            return b.getStartBoard();
        }

        @Override
        int[] puzzleLengths() {
            return lengths;
        }

        @Override
        long puzzleCount(int length) {
            return length > 0 && length < counts.length ? counts[length] : 0;
        }

        private int[] list(int length) {
            return lists.computeIfAbsent(length, n -> {
                int[] out = new int[(int) puzzleCount(n)];
                int k = 0;
                for (int i = 0; i < 900900 && k < out.length; i++) {
                    int r = b.getResult(i);
                    if (b.getDistance(i) == 2 * n - 1 && (r == 1 || r == 2) && b.getTurn(i) == r - 1) out[k++] = i;
                }
                return out;
            });
        }

        @Override
        long puzzle(int length, long k) {
            return list(length)[(int) k];
        }

        private final Map<Integer, int[]> sideLists = new HashMap<>();

        private int[] list(int length, int side) {
            return sideLists.computeIfAbsent(length * 2 + side, key -> {
                int[] all = list(length);
                return Arrays.stream(all).filter(i -> b.getTurn(i) == side).toArray();
            });
        }

        @Override
        long puzzleCount(int length, int side) {
            return length > 0 && length < counts.length && counts[length] > 0 ? list(length, side).length : 0;
        }

        @Override
        long randomPuzzle(int length, int side, Random rnd) {
            int[] l = list(length, side);
            if (l.length == 0) throw new IllegalStateException("No " + name + " puzzles of length " + length + " for " + (side == 0 ? "X" : "O"));
            return l[rnd.nextInt(l.length)];
        }
    }

    // =====================================================================
    // 5x5: the table from solver/solve.c (one byte per symmetry class of positions)
    // =====================================================================

    /**
     * The 5x5 game from solved_5x5_6_wins4.bin, written by solver/solve.c. Only wins of 4 or more moves are stored
     * (about 320,000 positions, as sorted lists per length, deflated: 0.5 MB); everything else is worked out:
     *   win in 1  some move makes three in a row
     *   win in 2  some move leaves the opponent lost in 2 plies: they can't win at once, they have a move, and every
     *             move they have lets us make three in a row
     *   win in 3  some move leaves the opponent lost in at most 4 plies: they can't win at once, they have a move,
     *             and every move they have lets us win in 1 or 2
     *   loss      every move leads to a position the opponent wins; the loss takes the longest of those, plus one
     *   draw      anything else (also: the side to move has no legal move)
     * Checked against the full table (solve.c, all 610 million positions, with 3-move wins stored) and, for the
     * worked-out 3-move wins, against the older file that stored them (tests/FiveCompare: 255 million positions).
     * Files with 3-move wins stored (minStored 3) and uncompressed files ("TWW1") still load.
     *
     * Positions are stored once per symmetry class: index = (class of X's pieces) * C(19, 6) + (rank of O's pieces
     * among the free squares, in the class's standard orientation), exactly as in solve.c. A position here is a long:
     * bit (square - 1) for X's pieces, and the same bits shifted up by 25 for O's.
     */
    static final class Five extends Rules {
        static final String FILE_NAME = "solved_5x5_6_wins4.bin";   // wins of 4+ moves stored
        private final int N, P, S, minLength;
        private final long MASK;
        private final long[][] bin = new long[33][33];
        private final int[][] tr;
        private int syms;                         // symmetries that keep the turn parity (all 8 on odd boards)
        private final int oddSq;
        private final int nx;                     // C(25, 6) piece sets
        private final long no;                    // C(19, 6)
        private int nClass;
        private final int[] classOf;              // X set rank -> class
        private final byte[] toRep;               // X set rank -> symmetries that turn it into its class's representative
        private final int[] repMask;              // class -> representative X set
        private final byte[][] freePos;           // class -> square -> position among free squares
        private final byte[][] freeSq;            // class -> list of free squares
        private final long nIdx;
        private final int[] adj;                  // square (0-based) -> bitmask of the squares next to it
        private final int[] lineMask;             // every line of three as a bitmask
        private int minStored, maxLen;
        private long[] counts = new long[0];      // counts[n] = wins in n moves (classes), for every length
        private int[][] lists = new int[0][];     // lists[n] = sorted indices of wins in n moves, n >= minStored
        private int[] lengths;
        private final Random sampler = new Random();
        /** Worked-out values of recently seen positions (cleared when it gets big). */
        private final Map<Long, Integer> cache = new HashMap<>();

        /** Loads the 5x5 file (6 pieces each); progress (0..1) is reported while reading. */
        Five(File file, DoubleConsumer progress) throws IOException {
            this(5, 6, 1, file, progress);
        }

        /** Any board the solver can write (used to check this reader against the 4x4 table too). */
        Five(int n, int p, int minLength, File file, DoubleConsumer progress) throws IOException {
            super(n + "x" + n, n, p);
            N = n;
            P = p;
            S = n * n;
            MASK = (1L << S) - 1;
            this.minLength = minLength;
            tr = new int[8][S];
            for (int i = 0; i <= 32; i++) {
                bin[i][0] = 1;
                for (int j = 1; j <= i; j++) bin[i][j] = bin[i - 1][j - 1] + (j <= i - 1 ? bin[i - 1][j] : 0);
            }
            int odd = 0;
            for (int s = 0; s < S; s++) if (((s % N) + (s / N)) % 2 == 1) odd |= 1 << s;
            oddSq = odd;
            for (int t = 0; t < 8; t++) for (int s = 0; s < S; s++) {
                int x = s % N, y = s / N;
                for (int r = 0; r < (t & 3); r++) {
                    int nx2 = N - 1 - y, ny2 = x;
                    x = nx2;
                    y = ny2;
                }
                if (t >= 4) x = N - 1 - x;
                tr[t][s] = y * N + x;
            }
            // Only symmetries that keep whose turn it is (all 8 on 5x5; on 4x4 quarter turns and mirrors flip it)
            for (int t = 0; t < 8; t++) {
                boolean keeps = true;
                for (int s = 0; s < S; s++) if ((((oddSq >> s) ^ (oddSq >> tr[t][s])) & 1) != 0) keeps = false;
                if (keeps) syms |= 1 << t;
            }
            nx = (int) bin[S][P];
            no = bin[S - P][P];
            classOf = new int[nx];
            toRep = new byte[nx];
            int[] rep = new int[nx];
            Arrays.fill(classOf, -1);
            repMask = new int[nx];
            for (int r = 0; r < nx; r++) {
                int m = unrankSet(r, S, P), best = Integer.MAX_VALUE;
                for (int t = 0; t < 8; t++) if ((syms >> t & 1) != 0) best = Math.min(best, xform(t, m));
                rep[r] = best;
                for (int t = 0; t < 8; t++) if ((syms >> t & 1) != 0 && xform(t, m) == best) toRep[r] |= (byte) (1 << t);
            }
            for (int r = 0; r < nx; r++) {
                int rr = rankSet(rep[r]);
                if (classOf[rr] == -1) {
                    classOf[rr] = nClass;
                    repMask[nClass++] = rep[r];
                }
            }
            for (int r = 0; r < nx; r++) classOf[r] = classOf[rankSet(rep[r])];
            freePos = new byte[nClass][S];
            freeSq = new byte[nClass][S];
            for (int c = 0; c < nClass; c++) {
                int k = 0;
                Arrays.fill(freePos[c], (byte) -1);
                for (int s = 0; s < S; s++) if ((repMask[c] >> s & 1) == 0) {
                    freePos[c][s] = (byte) k;
                    freeSq[c][k++] = (byte) s;
                }
            }
            nIdx = (long) nClass * no;
            adj = new int[S];
            for (int s = 0; s < S; s++) for (int t : neighbours(s + 1)) adj[s] |= 1 << (t - 1);
            lineMask = new int[lines.length];
            for (int i = 0; i < lines.length; i++) lineMask[i] = (1 << (lines[i][0] - 1)) | (1 << (lines[i][1] - 1)) | (1 << (lines[i][2] - 1));
            if (file == null) {                           // indexing only (for tests): no file
                lengths = new int[0];
                return;
            }
            try (DataInputStream raw = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 1 << 16))) {
                byte[] hdr = new byte[20];
                raw.readFully(hdr);
                java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(hdr).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                int magic = bb.getInt(), hn = bb.getInt(), hp = bb.getInt();
                minStored = bb.getInt();
                maxLen = bb.getInt();
                // "TWW1": the rest as is; "TWW2": the rest deflated (zlib)
                DataInputStream in = magic == 0x32575754
                        ? new DataInputStream(new BufferedInputStream(new java.util.zip.InflaterInputStream(raw), 1 << 16)) : raw;
                if ((magic != 0x31575754 && magic != 0x32575754) || hn != N || hp != P || minStored < 1 || minStored > 4 || maxLen < minStored || maxLen > 200) {
                    throw new IOException(file + " isn't the solved " + N + "x" + N + " file (" + P + " pieces each) this program expects.");
                }
                counts = new long[maxLen + 1];
                for (int k = 0; k <= maxLen; k++) counts[k] = readLong(in);
                lists = new int[maxLen + 1][];
                for (int k = 0; k < minStored; k++) lists[k] = new int[0];
                for (int k = minStored; k <= maxLen; k++) {
                    long c = readLong(in);
                    if (c != counts[k]) throw new IOException(file + " is damaged.");
                    int[] l = new int[(int) c];
                    long prev = 0;
                    for (int i = 0; i < l.length; i++) {
                        long d = 0;
                        int shift = 0, bt;
                        do {
                            bt = in.readUnsignedByte();
                            d |= (long) (bt & 0x7f) << shift;
                            shift += 7;
                        } while ((bt & 0x80) != 0);
                        prev = i == 0 ? d : prev + d;
                        if (prev >= nIdx) throw new IOException(file + " is damaged.");
                        l[i] = (int) prev;
                    }
                    lists[k] = l;
                    if (progress != null) progress.accept((double) (k - minStored + 1) / (maxLen - minStored + 1));
                }
                if (in != raw) in.close();
            }
            List<Integer> l = new ArrayList<>();
            for (int k = minLength; k <= maxLen; k++) if (counts[k] > 0) l.add(k);
            lengths = l.stream().mapToInt(Integer::intValue).toArray();
        }

        private static long readLong(DataInputStream in) throws IOException {
            long v = 0;
            for (int i = 0; i < 8; i++) v |= (long) in.readUnsignedByte() << (8 * i);
            return v;
        }

        /** Where the table might be: the working folder, a solver folder, or near the compiled classes. */
        static File find() {
            List<File> dirs = new ArrayList<>();
            dirs.add(new File("."));
            try {
                File d = new File(Five.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                if (d.isFile()) d = d.getParentFile();
                for (int i = 0; i <= 4 && d != null; i++, d = d.getParentFile()) dirs.add(d);
            } catch (Exception ignored) {
            }
            for (File d : dirs) {
                for (File f : new File[]{new File(d, FILE_NAME), new File(new File(d, "solver"), FILE_NAME)}) {
                    if (f.isFile()) return f;
                }
            }
            return null;
        }

        // ---- indexing (same as solve.c) ----
        private int xform(int t, int m) {
            int r = 0;
            while (m != 0) {
                int s = Integer.numberOfTrailingZeros(m);
                m &= m - 1;
                r |= 1 << tr[t][s];
            }
            return r;
        }

        private int rankSet(int m) {
            long r = 0;
            int k = 1;
            while (m != 0) {
                int s = Integer.numberOfTrailingZeros(m);
                m &= m - 1;
                r += bin[s][k++];
            }
            return (int) r;
        }

        private int unrankSet(long r, int n, int k) {
            int m = 0;
            for (int i = k; i >= 1; i--) {
                int c = i - 1;
                while (c + 1 < n && bin[c + 1][i] <= r) c++;
                r -= bin[c][i];
                m |= 1 << c;
            }
            return m;
        }

        long indexOf(int x, int o) {
            int xr = rankSet(x);
            int c = classOf[xr];
            int ts = toRep[xr] & 0xff;
            long best = Long.MAX_VALUE;
            while (ts != 0) {
                int t = Integer.numberOfTrailingZeros(ts);
                ts &= ts - 1;
                int ot = xform(t, o);
                long r = 0;
                int k = 1;
                while (ot != 0) {
                    int s = Integer.numberOfTrailingZeros(ot);
                    ot &= ot - 1;
                    r += bin[freePos[c][s]][k++];
                }
                best = Math.min(best, r);
            }
            return (long) c * no + best;
        }

        private long decode(long idx) {
            int c = (int) (idx / no);
            int f = unrankSet(idx % no, S - P, P), m = 0;
            while (f != 0) {
                int i = Integer.numberOfTrailingZeros(f);
                f &= f - 1;
                m |= 1 << freeSq[c][i];
            }
            return (repMask[c] & MASK) | ((long) m << S);
        }

        private int xs(long pos) {
            return (int) (pos & MASK);
        }

        private int os(long pos) {
            return (int) (pos >>> S);
        }

        // ---- Rules ----
        @Override
        int turn(long pos) {
            return (Integer.bitCount((xs(pos) | os(pos)) & oddSq) & 1) == 0 ? 0 : 1;
        }

        @Override
        int[] pieces(long pos) {
            int[] out = new int[2 * P];
            int k = 0;
            for (int m : new int[]{xs(pos), os(pos)}) {
                while (m != 0) {
                    int s = Integer.numberOfTrailingZeros(m);
                    m &= m - 1;
                    out[k++] = s + 1;
                }
            }
            return out;
        }

        @Override
        long fromPieces(int[] squares) {
            if (squares.length != 2 * P) throw new IllegalArgumentException("A 5x5 position has 12 pieces.");
            long x = 0, o = 0;
            for (int i = 0; i < 2 * P; i++) {
                int s = squares[i];
                if (s < 1 || s > S) throw new IllegalArgumentException("Bad square " + s + ".");
                long bit = 1L << (s - 1);
                if (((x | o) & bit) != 0) throw new IllegalArgumentException("Two pieces can't share a square.");
                if (i < P) x |= bit;
                else o |= bit;
            }
            return x | (o << S);
        }

        @Override
        long swapColors(long pos) {
            return os(pos) | ((long) xs(pos) << S);
        }

        @Override
        int ownerOf(long pos, int square) {
            int bit = 1 << (square - 1);
            return (xs(pos) & bit) != 0 ? 0 : (os(pos) & bit) != 0 ? 1 : -1;
        }

        private int lineMask(int m) {
            for (int[] l : lines) {
                int lm = (1 << (l[0] - 1)) | (1 << (l[1] - 1)) | (1 << (l[2] - 1));
                if ((m & lm) == lm) return 1;
            }
            return 0;
        }

        @Override
        int lineStatus(long pos) {
            return lineMask(xs(pos)) | (lineMask(os(pos)) << 1);
        }

        @Override
        int result(long pos) {
            int ls = lineStatus(pos);
            if (ls == 3) return 3;
            if (ls != 0) return ls;                       // a line on the board: that side has won
            int c = code(pos);
            if (c < 2) return 0;
            int mover = turn(pos);
            return ((c - 2) & 1) == 1 ? mover + 1 : 2 - mover;
        }

        @Override
        int distance(long pos) {
            if (lineStatus(pos) != 0) return 0;
            int c = code(pos);
            return c < 2 ? 0 : c - 2;
        }

        // ---- working out values from the stored wins ----
        private boolean hasLine(int m) {
            for (int L : lineMask) if ((m & L) == L) return true;
            return false;
        }

        /** Can the side with pieces me (opponent op) make three in a row with one move? */
        private boolean win1(int me, int op) {
            int occ = me | op;
            for (int L : lineMask) {
                int in = me & L;
                if (Integer.bitCount(in) != 2) continue;
                int gap = L & ~in;
                if ((gap & occ) != 0) continue;
                if ((adj[Integer.numberOfTrailingZeros(gap)] & me & ~L) != 0) return true;   // a piece from outside steps in
            }
            return false;
        }

        private boolean hasMove(int me, int occ) {
            int m = me;
            while (m != 0) {
                int s = Integer.numberOfTrailingZeros(m);
                m &= m - 1;
                if ((adj[s] & ~occ & (int) MASK) != 0) return true;
            }
            return false;
        }

        /** The side to move (me) loses in exactly 2 plies. */
        private boolean lost2(int me, int op) {
            int occ = me | op;
            if (win1(me, op) || !hasMove(me, occ)) return false;
            int mm = me;
            while (mm != 0) {
                int s = Integer.numberOfTrailingZeros(mm);
                mm &= mm - 1;
                int free = adj[s] & ~occ;
                while (free != 0) {
                    int t = Integer.numberOfTrailingZeros(free);
                    free &= free - 1;
                    int m2 = (me & ~(1 << s)) | (1 << t);
                    if (hasLine(m2) || !win1(op, m2)) return false;
                }
            }
            return true;
        }

        /** The side to move (me) loses in at most 4 plies: every move lets the opponent win in 1 or 2 moves. */
        private boolean lost4(int me, int op) {
            int occ = me | op;
            if (win1(me, op) || !hasMove(me, occ)) return false;
            int mm = me;
            while (mm != 0) {
                int s = Integer.numberOfTrailingZeros(mm);
                mm &= mm - 1;
                int free = adj[s] & ~occ;
                while (free != 0) {
                    int t = Integer.numberOfTrailingZeros(free);
                    free &= free - 1;
                    int m2 = (me & ~(1 << s)) | (1 << t);
                    if (hasLine(m2) || !(win1(op, m2) || win2(op, m2))) return false;
                }
            }
            return true;
        }

        /** Some move leaves the opponent lost in at most 4 plies (a win in 3 moves, if there's no win in 1 or 2). */
        private boolean win3(int me, int op) {
            int occ = me | op, mm = me;
            while (mm != 0) {
                int s = Integer.numberOfTrailingZeros(mm);
                mm &= mm - 1;
                int free = adj[s] & ~occ;
                while (free != 0) {
                    int t = Integer.numberOfTrailingZeros(free);
                    free &= free - 1;
                    if (lost4(op, (me & ~(1 << s)) | (1 << t))) return true;
                }
            }
            return false;
        }

        private boolean win2(int me, int op) {
            int occ = me | op, mm = me;
            while (mm != 0) {
                int s = Integer.numberOfTrailingZeros(mm);
                mm &= mm - 1;
                int free = adj[s] & ~occ;
                while (free != 0) {
                    int t = Integer.numberOfTrailingZeros(free);
                    free &= free - 1;
                    if (lost2(op, (me & ~(1 << s)) | (1 << t))) return true;
                }
            }
            return false;
        }

        /** Length (moves) of a stored win, or 0. */
        private int storedLen(int x, int o) {
            int idx = (int) indexOf(x, o);
            for (int k = minStored; k <= maxLen; k++) if (Arrays.binarySearch(lists[k], idx) >= 0) return k;
            return 0;
        }

        /** Plies to win for the side to move (me), or 0 if it isn't winning. No lines on the board. */
        private int winDist(int me, int op, boolean meIsX) {
            if (win1(me, op)) return 1;
            int s = meIsX ? storedLen(me, op) : storedLen(op, me);
            if (s > 0) return 2 * s - 1;
            if (win2(me, op)) return 3;
            if (minStored > 3 && win3(me, op)) return 5;   // wins in 3 moves aren't stored in files starting at 4
            return 0;
        }

        /** For tests: plies to win for the side to move (0 = not winning); the position must have no line. */
        int winPliesForTest(long pos) {
            boolean xm = turn(pos) == 0;
            int x = xs(pos), o = os(pos);
            return winDist(xm ? x : o, xm ? o : x, xm);
        }

        /** 0 draw, 1 not a real position, d + 2 = decided in d plies (odd: the side to move wins). As in solve.c. */
        synchronized int code(long pos) {
            Integer cached = cache.get(pos);
            if (cached != null) return cached;
            int x = xs(pos), o = os(pos);
            boolean xm = turn(pos) == 0;
            int me = xm ? x : o, op = xm ? o : x, occ = x | o;
            int result;
            if (hasLine(me)) result = 1;
            else if (hasLine(op)) result = 2;
            else if (!hasMove(me, occ)) result = 0;
            else {
                int w = winDist(me, op, xm);
                if (w > 0) result = w + 2;
                else {
                    int worst = -1;
                    boolean draw = false;
                    int mm = me;
                    outer:
                    while (mm != 0) {
                        int s = Integer.numberOfTrailingZeros(mm);
                        mm &= mm - 1;
                        int free = adj[s] & ~occ;
                        while (free != 0) {
                            int t = Integer.numberOfTrailingZeros(free);
                            free &= free - 1;
                            int d = winDist(op, (me & ~(1 << s)) | (1 << t), !xm);
                            if (d == 0) {
                                draw = true;
                                break outer;
                            }
                            worst = Math.max(worst, d);
                        }
                    }
                    result = draw ? 0 : worst + 1 + 2;
                }
            }
            if (cache.size() > 500_000) cache.clear();
            cache.put(pos, result);
            return result;
        }

        @Override
        long[] moves(long pos) {
            if (lineStatus(pos) != 0) return new long[0];
            int x = xs(pos), o = os(pos), occ = x | o;
            boolean xm = turn(pos) == 0;
            int me = xm ? x : o, mm = me;
            long[] out = new long[4 * P];
            int k = 0;
            while (mm != 0) {
                int s = Integer.numberOfTrailingZeros(mm);
                mm &= mm - 1;
                for (int t : neighbours(s + 1)) {
                    int tb = 1 << (t - 1);
                    if ((occ & tb) != 0) continue;
                    int m2 = (me & ~(1 << s)) | tb;
                    out[k++] = xm ? ((m2 & MASK) | ((long) o << S)) : ((x & MASK) | ((long) m2 << S));
                }
            }
            return Arrays.copyOf(out, k);
        }

        @Override
        long number(long pos) {
            return indexOf(xs(pos), os(pos));
        }

        @Override
        long fromNumber(long number) {
            if (number < 0 || number >= nIdx) throw new IllegalArgumentException("Enter a position number from 0 to " + (nIdx - 1) + ".");
            long pos = decode(number);
            if (indexOf(xs(pos), os(pos)) != number) {
                throw new IllegalArgumentException("Number " + number + " isn't used: it would repeat a symmetric position "
                        + "that's stored under a smaller number.");
            }
            return pos;
        }

        @Override
        long maxNumber() {
            return nIdx - 1;
        }

        @Override
        int[] puzzleLengths() {
            return lengths;
        }

        @Override
        long puzzleCount(int length) {
            return length >= 0 && length < counts.length ? counts[length] : 0;
        }

        /**
         * A puzzle of this length. Stored lengths: the k-th of the list. Shorter wins (1 and 2 moves, and 3 in the 5x5
         * file) aren't stored: random positions are tried until one is (about 1 in 3 is a win in 1, about 1 in 50 a
         * win in 2, about 1 in 400 a win in 3), so k is ignored.
         */
        @Override
        long puzzle(int length, long k) {
            if (length >= minStored) return decode(lists[length][(int) k]);
            return sample(length, -1, sampler);
        }

        private final Map<Integer, int[]> sideLists = new HashMap<>();

        private synchronized int[] storedList(int length, int side) {
            return sideLists.computeIfAbsent(length * 2 + side,
                    key -> Arrays.stream(lists[length]).filter(i -> turn(decode(i)) == side).toArray());
        }

        @Override
        long puzzleCount(int length, int side) {
            if (length < 0 || length >= counts.length || counts[length] == 0) return 0;
            return length >= minStored ? storedList(length, side).length : counts[length];   // short ones: both sides have plenty
        }

        @Override
        long randomPuzzle(int length, int side, Random rnd) {
            if (length < minStored) return randomOrientation(sample(length, side, rnd), rnd);
            int[] l = storedList(length, side);
            if (l.length == 0) throw new IllegalStateException("No " + name + " puzzles of length " + length + " for " + (side == 0 ? "X" : "O"));
            return randomOrientation(decode(l[rnd.nextInt(l.length)]), rnd);
        }

        /** Random positions until one is a win in exactly this many moves (side -1: either side to move). */
        private long sample(int length, int side, Random rnd) {
            int want = 2 * length - 1 + 2;
            int[] sq = new int[S];
            for (int tries = 0; tries < 1_000_000; tries++) {
                for (int i = 0; i < S; i++) sq[i] = i;
                int x = 0, o = 0;
                for (int i = 0; i < 2 * P; i++) {
                    int j = i + rnd.nextInt(S - i);
                    int t = sq[i];
                    sq[i] = sq[j];
                    sq[j] = t;
                    if (i < P) x |= 1 << sq[i];
                    else o |= 1 << sq[i];
                }
                long pos = (x & MASK) | ((long) o << S);
                if ((side >= 0 && turn(pos) != side) || lineStatus(pos) != 0 || !hasMove(turn(pos) == 0 ? x : o, x | o)) continue;
                if (winPliesForTest(pos) + 2 == want) return pos;   // the same as code(pos) == want, without working out losses
            }
            throw new IllegalStateException("No puzzle of length " + length + " found.");
        }

        @Override
        long randomOrientation(long pos, Random rnd) {
            int t;
            do t = rnd.nextInt(8); while ((syms >> t & 1) == 0);
            return (xform(t, xs(pos)) & MASK) | ((long) xform(t, os(pos)) << S);
        }

        /** For checking the port against solve.c: the index of a position given as two masks. */
        long indexForTest(int x, int o) {
            return indexOf(x, o);
        }

        int classes() {
            return nClass;
        }
    }
}
