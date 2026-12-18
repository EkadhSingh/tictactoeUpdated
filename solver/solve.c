/*
 * Retrograde solver for "three in a row" on an N x N board (N <= 5), P pieces per side.
 *
 * Rules: on your turn move one of your pieces one square up, down, left or right into an empty square. Three in a row
 * (across, down or diagonally) wins. If the side to move has no legal move, the game is a draw. Whose turn it is
 * follows from the position: X is to move when the sum of (row + column) over all pieces is even (as on 4x4).
 *
 * Positions are stored once per symmetry class (the 8 rotations and reflections of the board keep adjacency, lines
 * and the turn parity). Index = (class of X's piece set) * C(N*N - P, P) + (rank of O's pieces among the squares X
 * leaves free, after turning the position into its standard orientation).
 *
 * One byte per position:
 *   0       draw (also "not decided yet" while solving)
 *   1       not a real position: both sides have three in a row, the side to move already has three in a row, or an
 *           index that isn't the standard form of its position
 *   d + 2   decided in d plies with best play: d odd = the side to move wins, d even = it loses (d = 0: already lost)
 * Plus one byte per position while solving: how many different positions its moves lead to that aren't decided yet.
 *
 * Usage: solve N P out.bin|- [wins=FILE] [min=3|4] [checkderived] [check.txt]
 *          out.bin       the full value table ("-": don't write it)
 *          wins=FILE     also write the compact file the game reads: wins of `min` or more moves (default 4)
 *          checkderived  work every position out the compact way and compare with the full table
 *          check.txt     (4x4 only) compare with a table exported from the Java game
 *        solve verify N P table.bin
 */
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#include <zlib.h>
#ifdef _OPENMP
#include <omp.h>
#endif

static int N, P, S;                 // board side, pieces per side, squares
static uint64_t BIN[33][33];        // binomial coefficients
static uint32_t LINES[64]; static int NLINES;
static int NB[25][4], NNB[25];
static uint8_t TR[8][25];           // TR[t][s] = where square s goes under symmetry t
static uint32_t ADJ[25];            // squares next to each square
static uint32_t ODDSQ;              // squares with odd row + column
static uint8_t SYMS;                // symmetries used: those that keep the turn parity (all 8 on 5x5; 4 of 8 on 4x4)

static uint32_t NX;                 // number of X piece sets = C(S, P)
static uint32_t NCLASS;             // number of symmetry classes of X piece sets
static uint64_t NO;                 // C(S - P, P): ways to place O on the squares X leaves free
static uint64_t NIDX;               // table size = NCLASS * NO
static uint32_t *classOf;           // X set rank -> class id
static uint8_t *toRep;              // X set rank -> bit t set if symmetry t turns this set into its class representative
static uint32_t *repMask;           // class id -> representative X set (bitmask)
static uint8_t (*freePos)[25];      // class id -> square -> position among the free squares (255 if taken by X)
static uint8_t (*freeSq)[25];       // class id -> list of free squares, ascending

static uint8_t *val, *cnt;

static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec * 1e-9; }

static inline int hasLine(uint32_t m) {
    for (int i = 0; i < NLINES; i++) if ((m & LINES[i]) == LINES[i]) return 1;
    return 0;
}
static inline uint32_t xform(int t, uint32_t m) {
    uint32_t r = 0;
    while (m) { int s = __builtin_ctz(m); m &= m - 1; r |= 1u << TR[t][s]; }
    return r;
}
static inline uint32_t rankSet(uint32_t m) {          // combinatorial rank of a P-subset of the S squares
    uint32_t r = 0; int k = 1;
    while (m) { int s = __builtin_ctz(m); m &= m - 1; r += (uint32_t) BIN[s][k++]; }
    return r;
}
static uint32_t unrankSet(uint64_t r, int n, int k) {  // P-subset of {0..n-1} with this rank, as a bitmask
    uint32_t m = 0;
    for (int i = k; i >= 1; i--) {
        int c = i - 1;
        while (c + 1 < n && BIN[c + 1][i] <= r) c++;
        r -= BIN[c][i];
        m |= 1u << c;
    }
    return m;
}
static inline int xToMove(uint32_t x, uint32_t o) { return (__builtin_popcount((x | o) & ODDSQ) & 1) == 0; }

/** Index of a position (X pieces x, O pieces o). */
static inline uint64_t indexOf(uint32_t x, uint32_t o) {
    uint32_t xr = rankSet(x);
    uint32_t c = classOf[xr];
    uint8_t ts = toRep[xr];
    uint64_t best = UINT64_MAX;
    while (ts) {
        int t = __builtin_ctz(ts); ts &= ts - 1;
        uint32_t ot = xform(t, o);
        uint64_t r = 0; int k = 1;
        while (ot) { int s = __builtin_ctz(ot); ot &= ot - 1; r += BIN[freePos[c][s]][k++]; }
        if (r < best) best = r;
    }
    return (uint64_t) c * NO + best;
}
static inline void decode(uint64_t idx, uint32_t *x, uint32_t *o) {
    uint32_t c = (uint32_t) (idx / NO);
    uint32_t f = unrankSet(idx % NO, S - P, P), m = 0;
    while (f) { int i = __builtin_ctz(f); f &= f - 1; m |= 1u << freeSq[c][i]; }
    *x = repMask[c];
    *o = m;
}

/** Distinct indices of the positions the side to move can reach. Returns how many. */
static int children(uint32_t x, uint32_t o, uint64_t *out) {
    int xm = xToMove(x, o), n = 0;
    uint32_t me = xm ? x : o, occ = x | o, mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        for (int k = 0; k < NNB[s]; k++) {
            int t = NB[s][k];
            if (occ >> t & 1) continue;
            uint32_t m2 = (me & ~(1u << s)) | (1u << t);
            uint64_t ci = xm ? indexOf(m2, o) : indexOf(x, m2);
            int dup = 0;
            for (int j = 0; j < n; j++) if (out[j] == ci) { dup = 1; break; }
            if (!dup) out[n++] = ci;
        }
    }
    return n;
}
/** Distinct indices of the positions that lead here in one move (the side that just moved steps a piece back). */
static int parents(uint32_t x, uint32_t o, uint64_t *out) {
    int xm = xToMove(x, o), n = 0;
    uint32_t last = xm ? o : x, occ = x | o, mm = last;   // the side that just moved
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        for (int k = 0; k < NNB[s]; k++) {
            int t = NB[s][k];
            if (occ >> t & 1) continue;
            uint32_t m2 = (last & ~(1u << s)) | (1u << t);
            uint64_t pi = xm ? indexOf(x, m2) : indexOf(m2, o);
            int dup = 0;
            for (int j = 0; j < n; j++) if (out[j] == pi) { dup = 1; break; }
            if (!dup) out[n++] = pi;
        }
    }
    return n;
}

static void setup(void) {
    S = N * N;
    for (int i = 0; i <= 32; i++) { BIN[i][0] = 1; for (int j = 1; j <= i; j++) BIN[i][j] = BIN[i - 1][j - 1] + (j <= i - 1 ? BIN[i - 1][j] : 0); }
    int dx[4] = {1, 0, 1, 1}, dy[4] = {0, 1, 1, -1};
    for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) for (int k = 0; k < 4; k++) {
        int x2 = x + 2 * dx[k], y2 = y + 2 * dy[k];
        if (x2 < 0 || x2 >= N || y2 < 0 || y2 >= N) continue;
        LINES[NLINES++] = (1u << (y * N + x)) | (1u << ((y + dy[k]) * N + x + dx[k])) | (1u << (y2 * N + x2));
    }
    for (int s = 0; s < S; s++) {
        int x = s % N, y = s / N;
        if (y > 0) NB[s][NNB[s]++] = s - N;
        if (x > 0) NB[s][NNB[s]++] = s - 1;
        if (y < N - 1) NB[s][NNB[s]++] = s + N;
        if (x < N - 1) NB[s][NNB[s]++] = s + 1;
        if ((x + y) & 1) ODDSQ |= 1u << s;
    }
    for (int t = 0; t < 8; t++) for (int s = 0; s < S; s++) {
        int x = s % N, y = s / N;
        for (int r = 0; r < (t & 3); r++) { int nx = N - 1 - y, ny = x; x = nx; y = ny; }
        if (t >= 4) x = N - 1 - x;
        TR[t][s] = (uint8_t) (y * N + x);
    }
    // A symmetry may only be used if it keeps whose turn it is. On odd boards (5x5) all 8 do; on even boards (4x4)
    // the quarter turns and mirror images flip the parity (they'd need X and O swapped too), so only 4 are used.
    for (int t = 0; t < 8; t++) {
        int keeps = 1;
        for (int s = 0; s < S; s++) if (((ODDSQ >> s) ^ (ODDSQ >> TR[t][s])) & 1) keeps = 0;
        if (keeps) SYMS |= 1u << t;
    }

    NX = (uint32_t) BIN[S][P];
    NO = BIN[S - P][P];
    classOf = malloc(NX * sizeof(uint32_t));
    toRep = calloc(NX, 1);
    uint32_t *rep = malloc(NX * sizeof(uint32_t));
    for (uint32_t r = 0; r < NX; r++) classOf[r] = UINT32_MAX;
    repMask = malloc(NX * sizeof(uint32_t));
    NCLASS = 0;
    for (uint32_t r = 0; r < NX; r++) {
        uint32_t m = unrankSet(r, S, P), best = UINT32_MAX;
        for (int t = 0; t < 8; t++) if (SYMS >> t & 1) { uint32_t mt = xform(t, m); if (mt < best) best = mt; }
        rep[r] = best;
        for (int t = 0; t < 8; t++) if ((SYMS >> t & 1) && xform(t, m) == best) toRep[r] |= 1u << t;
    }
    for (uint32_t r = 0; r < NX; r++) {             // number the classes in order of their representatives
        uint32_t rr = rankSet(rep[r]);
        if (classOf[rr] == UINT32_MAX) { classOf[rr] = NCLASS; repMask[NCLASS++] = rep[r]; }
    }
    for (uint32_t r = 0; r < NX; r++) classOf[r] = classOf[rankSet(rep[r])];
    free(rep);
    freePos = malloc((size_t) NCLASS * 25);
    freeSq = malloc((size_t) NCLASS * 25);
    for (uint32_t c = 0; c < NCLASS; c++) {
        int k = 0;
        for (int s = 0; s < 25; s++) freePos[c][s] = 255;
        for (int s = 0; s < S; s++) if (!(repMask[c] >> s & 1)) { freePos[c][s] = (uint8_t) k; freeSq[c][k++] = (uint8_t) s; }
    }
    NIDX = (uint64_t) NCLASS * NO;
    for (int s = 0; s < S; s++) for (int k = 0; k < NNB[s]; k++) ADJ[s] |= 1u << NB[s][k];
}

// ---------------------------------------------------------------------------------------------------------------
// The compact format: only wins of MIN_STORED or more moves are stored (4 by default; `min=3` stores 3 too).
// Everything else is worked out:
//   win in 1   some move makes three in a row
//   win in 2   some move leaves the opponent lost in 2 plies: they can't win at once, have a move, and every move
//              they have lets us make three in a row
//   win in 3   (when not stored) some move leaves the opponent lost in at most 4 plies: they can't win at once,
//              have a move, and every move they have lets us win in 1 or 2
//   loss       every move leads to a position the opponent wins (the longest of those, plus one)
//   draw       anything else (including: the side to move has no legal move)
// ---------------------------------------------------------------------------------------------------------------
static int MIN_STORED = 4;

/** Can the side with pieces me (opponent op) make three in a row with one move? */
static inline int win1(uint32_t me, uint32_t op) {
    uint32_t occ = me | op;
    for (int i = 0; i < NLINES; i++) {
        uint32_t L = LINES[i], in = me & L;
        if (__builtin_popcount(in) != 2) continue;
        uint32_t gap = L & ~in;
        if (gap & occ) continue;
        int t = __builtin_ctz(gap);
        if (ADJ[t] & me & ~L) return 1;                 // a piece from outside the line can step into the gap
    }
    return 0;
}
static inline int hasMove(uint32_t me, uint32_t occ) {
    uint32_t m = me;
    while (m) { int s = __builtin_ctz(m); m &= m - 1; if (ADJ[s] & ~occ) return 1; }
    return 0;
}
/** The side to move (me) loses in exactly 2 plies. */
static int lost2(uint32_t me, uint32_t op) {
    uint32_t occ = me | op;
    if (win1(me, op) || !hasMove(me, occ)) return 0;
    uint32_t mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        uint32_t free = ADJ[s] & ~occ;
        while (free) {
            int t = __builtin_ctz(free); free &= free - 1;
            uint32_t m2 = (me & ~(1u << s)) | (1u << t);
            if (hasLine(m2)) return 0;                    // that move wins instead
            if (!win1(op, m2)) return 0;                  // a move that doesn't lose at once
        }
    }
    return 1;
}
static int win2(uint32_t me, uint32_t op) {
    uint32_t occ = me | op, mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        uint32_t free = ADJ[s] & ~occ;
        while (free) {
            int t = __builtin_ctz(free); free &= free - 1;
            uint32_t m2 = (me & ~(1u << s)) | (1u << t);
            if (lost2(op, m2)) return 1;
        }
    }
    return 0;
}
/** The side to move (me) loses in at most 4 plies: every move lets the opponent win in 1 or 2 moves. */
static int lost4(uint32_t me, uint32_t op) {
    uint32_t occ = me | op;
    if (win1(me, op) || !hasMove(me, occ)) return 0;
    uint32_t mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        uint32_t free = ADJ[s] & ~occ;
        while (free) {
            int t = __builtin_ctz(free); free &= free - 1;
            uint32_t m2 = (me & ~(1u << s)) | (1u << t);
            if (hasLine(m2)) return 0;
            if (!win1(op, m2) && !win2(op, m2)) return 0;
        }
    }
    return 1;
}
static int win3(uint32_t me, uint32_t op) {
    uint32_t occ = me | op, mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        uint32_t free = ADJ[s] & ~occ;
        while (free) {
            int t = __builtin_ctz(free); free &= free - 1;
            if (lost4(op, (me & ~(1u << s)) | (1u << t))) return 1;
        }
    }
    return 0;
}
/** Length (in moves) of a stored win, or 0. Here read from the full table; the game reads its lists instead. */
static int storedLen(uint32_t x, uint32_t o) {
    int c = val[indexOf(x, o)], d = c - 2;
    return (c >= 2 && (d & 1) && (d + 1) / 2 >= MIN_STORED) ? (d + 1) / 2 : 0;
}
/** Plies to win for the side to move (me), or 0 if it isn't winning. No lines on the board. */
static int winDist(uint32_t me, uint32_t op, int meIsX) {
    if (win1(me, op)) return 1;
    int s = meIsX ? storedLen(me, op) : storedLen(op, me);
    if (s) return 2 * s - 1;
    if (win2(me, op)) return 3;
    if (MIN_STORED > 3 && win3(me, op)) return 5;
    return 0;
}
/** The stored byte, worked out the compact way. */
static int derived(uint32_t x, uint32_t o) {
    int xm = xToMove(x, o);
    uint32_t me = xm ? x : o, op = xm ? o : x, occ = x | o;
    if (hasLine(me)) return 1;
    if (hasLine(op)) return 2;
    if (!hasMove(me, occ)) return 0;
    int w = winDist(me, op, xm);
    if (w) return w + 2;
    int worst = -1;
    uint32_t mm = me;
    while (mm) {
        int s = __builtin_ctz(mm); mm &= mm - 1;
        uint32_t free = ADJ[s] & ~occ;
        while (free) {
            int t = __builtin_ctz(free); free &= free - 1;
            uint32_t m2 = (me & ~(1u << s)) | (1u << t);
            int d = winDist(op, m2, !xm);
            if (!d) return 0;                             // a move that doesn't hand the opponent a win: draw
            if (d > worst) worst = d;
        }
    }
    return worst + 1 + 2;
}
// The file body is built in memory and written deflated (zlib), after an uncompressed 20-byte header.
static uint8_t *body; static size_t bodyLen, bodyCap;
static void put(const void *p, size_t n) {
    if (bodyLen + n > bodyCap) { bodyCap = (bodyCap + n) * 2; body = realloc(body, bodyCap); if (!body) { perror("realloc"); exit(1); } }
    memcpy(body + bodyLen, p, n); bodyLen += n;
}
static void putVar(uint64_t v) {
    uint8_t b;
    while (v >= 0x80) { b = (uint8_t) ((v & 0x7f) | 0x80); put(&b, 1); v >>= 7; }
    b = (uint8_t) v; put(&b, 1);
}
/**
 * Writes the compact file: header ("TWW2", N, P, MIN_STORED, maxLen), then deflated: how many wins of each length,
 * then for each stored length its count and its sorted indices (first index, then differences, as varints).
 */
static void writeWins(const char *path, int maxLen) {
    FILE *f = fopen(path, "wb");
    if (!f) { perror(path); exit(1); }
    uint64_t counts[64] = {0};
    for (uint64_t i = 0; i < NIDX; i++) { int c = val[i], d = c - 2; if (c >= 2 && (d & 1)) counts[(d + 1) / 2]++; }
    uint32_t hdr[5] = {0x32575754u /* "TWW2" */, (uint32_t) N, (uint32_t) P, (uint32_t) MIN_STORED, (uint32_t) maxLen};
    fwrite(hdr, sizeof hdr, 1, f);
    bodyLen = 0;
    put(counts, sizeof(uint64_t) * ((size_t) maxLen + 1));
    for (int n = MIN_STORED; n <= maxLen; n++) {
        put(&counts[n], sizeof(uint64_t));
        uint64_t prev = 0, k = 0;
        for (uint64_t i = 0; i < NIDX; i++) {
            int c = val[i], d = c - 2;
            if (c >= 2 && (d & 1) && (d + 1) / 2 == n) { putVar(k == 0 ? i : i - prev); prev = i; k++; }
        }
    }
    uLongf zl = compressBound(bodyLen);
    uint8_t *z = malloc(zl);
    if (!z || compress2(z, &zl, body, bodyLen, 9) != Z_OK) { fprintf(stderr, "compress failed\n"); exit(1); }
    fwrite(z, 1, zl, f);
    free(z);
    long size = ftell(f);
    fclose(f);
    printf("wrote %s (%ld bytes): wins of %d+ moves stored, shorter ones worked out\n", path, size, MIN_STORED);
}

/**
 * Checks a solved table completely: every position's stored value must equal what its moves give, using the stored
 * values of the positions they lead to. If every entry passes, the table is right (by induction on the number of
 * plies: lost-in-0 positions are fixed by the rules, and each longer result is backed by its children).
 */
static int verify(const char *file) {
    FILE *f = fopen(file, "rb");
    uint32_t hdr[4]; uint64_t n;
    if (!f || fread(hdr, sizeof hdr, 1, f) != 1 || fread(&n, sizeof n, 1, f) != 1 || hdr[1] != (uint32_t) N || hdr[2] != (uint32_t) P || n != NIDX) {
        fprintf(stderr, "not a table for this board\n"); return 1;
    }
    val = malloc(NIDX);
    if (fread(val, 1, NIDX, f) != NIDX) { fprintf(stderr, "short file\n"); return 1; }
    fclose(f);
    double t0 = now();
    uint64_t bad = 0, checked = 0;
    #pragma omp parallel for schedule(dynamic, 65536) reduction(+:bad,checked)
    for (uint64_t i = 0; i < NIDX; i++) {
        uint32_t x, o; uint64_t kids[32];
        decode(i, &x, &o);
        int want;
        if (indexOf(x, o) != i) want = 1;
        else {
            int xm = xToMove(x, o);
            if (hasLine(xm ? x : o)) want = 1;
            else if (hasLine(xm ? o : x)) want = 2;
            else {
                int k = children(x, o, kids), bestWin = 0, worstLoss = -1, allWin = 1;
                for (int j = 0; j < k; j++) {
                    int c = val[kids[j]];
                    if (c >= 2 && ((c - 2) & 1) == 0) { int w = c - 2 + 1; if (!bestWin || w < bestWin) bestWin = w; }   // child lost
                    if (c >= 2 && ((c - 2) & 1) == 1) { if (c - 2 + 1 > worstLoss) worstLoss = c - 2 + 1; }       // child won
                    else allWin = 0;
                    if (c == 1) { bad++; }                                                                    // never a real child
                }
                if (k == 0) want = 0;
                else if (bestWin) want = bestWin + 2;
                else if (allWin) want = worstLoss + 2;
                else want = 0;
            }
        }
        checked++;
        if (val[i] != want) { if (bad < 10) printf("index %llu: stored %d, children say %d\n", (unsigned long long) i, val[i], want); bad++; }
    }
    printf("verified %llu entries in %.0f s: %llu problems\n", (unsigned long long) checked, now() - t0, (unsigned long long) bad);
    return bad != 0;
}

int main(int argc, char **argv) {
    if (argc >= 5 && strcmp(argv[1], "verify") == 0) { N = atoi(argv[2]); P = atoi(argv[3]); setup(); return verify(argv[4]); }
    if (argc < 4) { fprintf(stderr, "usage: solve N P out.bin|- [wins=FILE] [min=3|4] [checkderived] [check.txt]   or   solve verify N P table.bin\n"); return 1; }
    N = atoi(argv[1]); P = atoi(argv[2]);
    if (N < 3 || N > 5 || P < 1 || 2 * P > N * N) { fprintf(stderr, "need 3 <= N <= 5 and 2P <= N*N\n"); return 1; }
    double t0 = now();
    setup();
    printf("%dx%d board, %d pieces each, %d symmetries: %u piece sets for X in %u classes; %llu positions to store\n",
           N, N, P, __builtin_popcount(SYMS), NX, NCLASS, (unsigned long long) NIDX);
    printf("memory: %.2f GB (values) + %.2f GB (counters)\n", NIDX / 1e9, NIDX / 1e9);
    fflush(stdout);
    val = malloc(NIDX); cnt = malloc(NIDX);
    if (!val || !cnt) { fprintf(stderr, "not enough memory\n"); return 1; }

    // ---- setup pass: lines on the board, positions with no legal move, and how many different moves each has ----
    uint64_t nBad = 0, nLost0 = 0, nStuck = 0;
    #pragma omp parallel for schedule(dynamic, 65536) reduction(+:nBad,nLost0,nStuck)
    for (uint64_t i = 0; i < NIDX; i++) {
        uint32_t x, o; uint64_t kids[32];
        decode(i, &x, &o);
        val[i] = 0; cnt[i] = 0;
        if (indexOf(x, o) != i) { val[i] = 1; nBad++; continue; }      // not the standard form: unused slot
        int xm = xToMove(x, o);
        int lineMe = hasLine(xm ? x : o), lineOp = hasLine(xm ? o : x);
        if (lineMe) { val[i] = 1; nBad++; continue; }                  // impossible or unreachable
        if (lineOp) { val[i] = 2; nLost0++; continue; }                // the opponent has three in a row: lost
        int n = children(x, o, kids);
        cnt[i] = (uint8_t) n;
        if (n == 0) nStuck++;                                          // no legal move: a draw (val stays 0)
        if ((i & ((1u << 24) - 1)) == 0 && i) {                         // progress about every 16 million positions
            printf("  setup %5.1f%%  (%.0f s)\n", 100.0 * i / NIDX, now() - t0);
            fflush(stdout);
        }
    }
    printf("setup: %.0f s; unused/impossible %llu, already lost %llu, no legal move (draw) %llu\n", now() - t0,
           (unsigned long long) nBad, (unsigned long long) nLost0, (unsigned long long) nStuck);
    fflush(stdout);

    // ---- retrograde, one ply at a time ----
    uint64_t perLevel[256] = {0};
    perLevel[0] = nLost0;
    int maxD = 0;
    for (int d = 0; d < 250; d++) {
        uint8_t code = (uint8_t) (d + 2), next = (uint8_t) (d + 3);
        uint64_t made = 0;
        #pragma omp parallel for schedule(dynamic, 65536) reduction(+:made)
        for (uint64_t i = 0; i < NIDX; i++) {
            if (val[i] != code) continue;
            uint32_t x, o; uint64_t par[32];
            decode(i, &x, &o);
            int n = parents(x, o, par);
            for (int j = 0; j < n; j++) {
                uint64_t q = par[j];
                if ((d & 1) == 0) {
                    // i is lost in d plies for its side to move, so q (whose move reaches it) wins in d + 1
                    uint8_t expect = 0;
                    if (cnt[q] != 0 && __atomic_compare_exchange_n(&val[q], &expect, next, 0, __ATOMIC_RELAXED, __ATOMIC_RELAXED)) made++;
                } else {
                    // i is won in d plies for its side to move: one more of q's moves hands the opponent a win
                    if (__atomic_load_n(&val[q], __ATOMIC_RELAXED) != 0) continue;
                    uint8_t left = __atomic_sub_fetch(&cnt[q], 1, __ATOMIC_RELAXED);
                    if (left == 0) { __atomic_store_n(&val[q], next, __ATOMIC_RELAXED); made++; }
                }
            }
        }
        perLevel[d + 1] = made;
        printf("ply %3d: %llu positions %s in %d plies  (%.0f s)\n", d + 1, (unsigned long long) made,
               ((d + 1) & 1) ? "won" : "lost", d + 1, now() - t0);
        fflush(stdout);
        if (made == 0) break;
        maxD = d + 1;
    }
    uint64_t draws = 0;
    for (uint64_t i = 0; i < NIDX; i++) if (val[i] == 0) draws++;
    printf("solved in %.0f s; longest result %d plies; draws %llu (incl. %llu with no legal move)\n", now() - t0, maxD,
           (unsigned long long) draws, (unsigned long long) nStuck);
    printf("puzzles (side to move wins in n moves), counted once per symmetry class:\n");
    for (int d = 1; d <= maxD; d += 2) printf("  win in %d: %llu\n", (d + 1) / 2, (unsigned long long) perLevel[d]);

    if (strcmp(argv[3], "-") != 0) {                    // "-": don't write the full table
        FILE *f = fopen(argv[3], "wb");
        if (!f) { perror(argv[3]); return 1; }
        uint32_t hdr[4] = {0x33525754u /* "TWR3" */, (uint32_t) N, (uint32_t) P, 1};
        fwrite(hdr, sizeof hdr, 1, f);
        fwrite(&NIDX, sizeof NIDX, 1, f);
        if (fwrite(val, 1, NIDX, f) != NIDX) { perror("write"); return 1; }
        fclose(f);
        printf("wrote %s\n", argv[3]);
    }
    const char *winsPath = NULL, *checkPath = NULL;
    int checkDerived = 0;
    for (int a = 4; a < argc; a++) {
        if (strncmp(argv[a], "wins=", 5) == 0) winsPath = argv[a] + 5;
        else if (strcmp(argv[a], "checkderived") == 0) checkDerived = 1;
        else if (strncmp(argv[a], "min=", 4) == 0) {
            MIN_STORED = atoi(argv[a] + 4);
            if (MIN_STORED < 3 || MIN_STORED > 4) { fprintf(stderr, "min must be 3 or 4\n"); return 1; }
        }
        else checkPath = argv[a];
    }
    if (winsPath) writeWins(winsPath, maxD / 2 + 1);
    if (checkDerived) {      // every position, worked out the compact way, must equal the full table
        double t1 = now();
        uint64_t bad = 0;
        #pragma omp parallel for schedule(dynamic, 65536) reduction(+:bad)
        for (uint64_t i = 0; i < NIDX; i++) {
            if (val[i] == 1) continue;                        // unused slots and impossible positions
            uint32_t x, o;
            decode(i, &x, &o);
            int d = derived(x, o);
            if (d != val[i]) { if (bad < 10) printf("index %llu: table %d, worked out %d\n", (unsigned long long) i, val[i], d); bad++; }
        }
        printf("compact format check: every position worked out and compared with the full table in %.0f s: %llu differences\n",
               now() - t1, (unsigned long long) bad);
    }
    if (checkPath) {          // compare with "xmask omask turn result dist" lines exported from the Java table
        FILE *c = fopen(checkPath, "r");
        unsigned xm, om; int turn, res, dist; long lines = 0, bad = 0;
        while (fscanf(c, "%u %u %d %d %d", &xm, &om, &turn, &res, &dist) == 5) {
            lines++;
            int xt = xToMove(xm, om);
            int expect;
            if (res == 3) expect = 1;
            else if (res != 0 && dist == 0) expect = (res == (xt ? 1 : 2)) ? 1 : 2;   // a line on the board
            else if (res == 0) expect = 0;
            else expect = dist + 2;
            int got = val[indexOf(xm, om)];
            if ((turn == 0) != xt || got != expect) { if (bad++ < 10) printf("mismatch x=%u o=%u turn=%d res=%d dist=%d: got %d want %d\n", xm, om, turn, res, dist, got, expect); }
        }
        printf("checked %ld positions against the Java table: %ld mismatches\n", lines, bad);
    }
    return 0;
}
