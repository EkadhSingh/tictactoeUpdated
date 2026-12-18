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
 * Usage: solve N P out.bin           (writes the value table)
 *        solve N P out.bin check.txt (4x4 only: also compares with a table exported from the Java game)
 */
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#ifdef _OPENMP
#include <omp.h>
#endif

static int N, P, S;                 // board side, pieces per side, squares
static uint64_t BIN[33][33];        // binomial coefficients
static uint32_t LINES[64]; static int NLINES;
static int NB[25][4], NNB[25];
static uint8_t TR[8][25];           // TR[t][s] = where square s goes under symmetry t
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
    if (argc < 4) { fprintf(stderr, "usage: solve N P out.bin [check.txt]   or   solve verify N P table.bin\n"); return 1; }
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

    FILE *f = fopen(argv[3], "wb");
    if (!f) { perror(argv[3]); return 1; }
    uint32_t hdr[4] = {0x33525754u /* "TWR3" */, (uint32_t) N, (uint32_t) P, 1};
    fwrite(hdr, sizeof hdr, 1, f);
    fwrite(&NIDX, sizeof NIDX, 1, f);
    if (fwrite(val, 1, NIDX, f) != NIDX) { perror("write"); return 1; }
    fclose(f);
    printf("wrote %s\n", argv[3]);

    if (argc > 4) {          // compare with "xmask omask turn result dist" lines exported from the Java table
        FILE *c = fopen(argv[4], "r");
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
