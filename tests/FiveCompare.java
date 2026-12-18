import java.io.File;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compares two compact 5x5 files position by position: for every position without a line, the plies to win for the
 * side to move must be the same (every other value is worked out from these, so equal here means equal everywhere).
 * Used to check that dropping the 3-move list (3+ file -> 4+ file) loses nothing:
 *   java -Xmx2g -cp out FiveCompare old_3plus.bin solved_5x5_6_wins4.bin
 */
public class FiveCompare {
    public static void main(String[] a) throws Exception {
        Rules.Five A = new Rules.Five(new File(a[0]), null), B = new Rules.Five(new File(a[1]), null);
        long n = A.maxNumber() + 1;
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        AtomicLong next = new AtomicLong(), checked = new AtomicLong(), diff = new AtomicLong(), wins3 = new AtomicLong();
        long t0 = System.currentTimeMillis();
        Thread[] ts = new Thread[threads];
        for (int t = 0; t < threads; t++) {
            ts[t] = new Thread(() -> {
                long c = 0, w3 = 0;
                while (true) {
                    long from = next.getAndAdd(1 << 20);
                    if (from >= n) break;
                    long to = Math.min(n, from + (1 << 20));
                    for (long i = from; i < to; i++) {
                        long pos;
                        try {
                            pos = A.fromNumber(i);
                        } catch (IllegalArgumentException e) {
                            continue;                     // not the standard form of its position
                        }
                        if (A.lineStatus(pos) != 0) continue;
                        int x = A.winPliesForTest(pos), y = B.winPliesForTest(pos);
                        c++;
                        if (x == 5) w3++;
                        if (x != y && diff.incrementAndGet() <= 10) System.out.println("index " + i + ": " + x + " vs " + y);
                    }
                    if ((from >> 20) % 64 == 0) System.out.printf("  %.0f%% after %d s%n", 100.0 * to / n, (System.currentTimeMillis() - t0) / 1000);
                }
                checked.addAndGet(c);
                wins3.addAndGet(w3);
            });
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        System.out.println("positions compared: " + checked + " (wins in 3 among them: " + wins3 + "), differences: " + diff
                + ", " + (System.currentTimeMillis() - t0) / 1000 + " s");
        System.out.println(diff.get() == 0 ? "SAME" : "DIFFERENT");
    }
}
