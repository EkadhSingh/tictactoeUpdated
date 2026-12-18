import java.io.File;

/** The compact reader (Rules.Five) on a 4x4 file from solve.c must agree with the 4x4 table (Rules.Four) everywhere. */
public class Compact44Check {
    public static void main(String[] a) throws Exception {
        Rules four = new Rules.Four(new Boards());
        Rules.Five c = new Rules.Five(4, 4, 1, new File(a[0]), null);
        int bad = 0, n = 0;
        for (long b = 0; b < 900900; b++) {
            long p = c.fromPieces(four.pieces(b));
            if (four.turn(b) != c.turn(p)) continue;      // the 4x4 table also keeps positions whose turn isn't the parity's
            n++;
            if (four.result(b) != c.result(p) || four.distance(b) != c.distance(p)) {
                if (bad++ < 10) System.out.println("board " + b + ": table " + four.result(b) + "/" + four.distance(b) + ", compact " + c.result(p) + "/" + c.distance(p));
            }
        }
        System.out.println(n + " positions compared, " + bad + " differences");
        System.out.println(bad == 0 ? "SAME" : "DIFFERENT");
    }
}
