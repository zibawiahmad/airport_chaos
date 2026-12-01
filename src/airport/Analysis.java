package airport;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** ANALYZE (module E), MATRIX (module F) and PERFECT_HASH (module G) reports. */
public final class Analysis {
    private Analysis() {}

    // ------------------------------------------------------------------ module E
    /** load[i] = # flights whose ORIGINAL start is in bucket i of the simulation day and status is DELAYED/CANCELLED. */
    public static long[] disruptionLoad(AirportSystem sys) {
        long day = sys.simulationDay();
        long[] load = new long[1440 / AirportSystem.STEP_MINUTES];
        for (Flight f : sys.allFlights()) {
            if (Flight.SCHEDULED.equals(f.status)) continue;
            long off = f.originalStart - day;
            if (off < 0 || off >= 1440) continue;          // only the official simulation date
            load[(int) (off / AirportSystem.STEP_MINUTES)]++;
        }
        return load;
    }

    public static String analyze(AirportSystem sys) {
        long day = sys.simulationDay();
        long[] load = disruptionLoad(sys);
        StringBuilder sb = new StringBuilder();
        sb.append("=== ANALYZE: disruption load per 5-minute bucket on ").append(TimeUtil.format(day).substring(0, 10)).append(" ===\n");
        long total = 0;
        StringBuilder nz = new StringBuilder();
        for (int i = 0; i < load.length; i++) {
            total += load[i];
            if (load[i] > 0) nz.append(String.format("b%d(%s)=%d ", i, TimeUtil.formatHM(day + i * 5L), load[i]));
        }
        sb.append("  buckets=").append(load.length).append("  disrupted flights=").append(total).append('\n');
        sb.append("  non-zero buckets: ").append(nz.length() == 0 ? "(none)" : nz.toString().trim()).append('\n');

        long t0 = System.nanoTime();
        MaxSubarray.Result dc = MaxSubarray.divideAndConquer(load);
        long t1 = System.nanoTime();
        MaxSubarray.Result bf = MaxSubarray.bruteForce(load);
        long t2 = System.nanoTime();
        if (dc.sum == 0) {
            sb.append("  All buckets are zero: maximum summed load = 0, NO disruption window (both algorithms return [0..0] by the tie rule).\n");
        } else {
            sb.append(String.format("  Divide & conquer : buckets %d..%d  = [%s, %s)  total load = %d%n",
                    dc.low, dc.high, TimeUtil.format(day + dc.low * 5L), TimeUtil.format(day + (dc.high + 1) * 5L), dc.sum));
        }
        sb.append(String.format("  O(n^2) reference : %s   -> %s%n", bf, bf.equals(dc) ? "MATCH" : "MISMATCH!"));
        sb.append(String.format("  time: D&C %.1f us, brute force %.1f us  (T(n)=2T(n/2)+O(n) => O(n log n))%n",
                (t1 - t0) / 1000.0, (t2 - t1) / 1000.0));
        sb.append("  Tie rule (both algorithms): larger sum, then shorter range, then earlier start.\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ module F
    public static List<String> airports(AirportSystem sys) {
        List<String> codes = new ArrayList<>();
        for (Flight f : sys.allFlights()) { codes.add(f.origin); codes.add(f.destination); }
        return Sorting.sortedUnique(codes);
    }

    private static int indexOf(List<String> sorted, String code) {
        int lo = 0, hi = sorted.size() - 1;      // binary search in the sorted code list
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int c = sorted.get(mid).compareTo(code);
            if (c == 0) return mid;
            if (c < 0) lo = mid + 1; else hi = mid - 1;
        }
        return -1;
    }

    /** A[i][j] = number of flights (all statuses, original file) from airport i to airport j. */
    public static long[][] odMatrix(AirportSystem sys, List<String> codes) {
        int n = codes.size();
        long[][] A = new long[n][n];
        for (Flight f : sys.allFlights()) A[indexOf(codes, f.origin)][indexOf(codes, f.destination)]++;
        return A;
    }

    public static String matrix(AirportSystem sys, int cutoff) {
        StringBuilder sb = new StringBuilder();
        List<String> codes = airports(sys);
        int n = codes.size();
        long[][] A = odMatrix(sys, codes);
        sb.append("=== MATRIX: origin->destination FLIGHT-COUNT matrix A (").append(n).append("x").append(n).append(", lexicographic codes) ===\n");
        sb.append(printMatrix(A, codes));
        long t0 = System.nanoTime();
        long[][] C1 = MatrixOps.classical(A, A);
        long t1 = System.nanoTime();
        long[][] C2 = MatrixOps.strassen(A, A, cutoff);
        long t2 = System.nanoTime();
        sb.append("\nA x A = two-leg route-count proxy (entry i,j = # (flight i->k, flight k->j) pairs; NOT passengers/connections):\n");
        sb.append(printMatrix(C1, codes));
        sb.append(String.format("Classical vs Strassen (cutoff=%d, padded to %d): %s   classical %.1f us, Strassen %.1f us%n",
                cutoff, nextPow2(n), MatrixOps.equal(C1, C2) ? "IDENTICAL" : "DIFFERENT!", (t1 - t0) / 1000.0, (t2 - t1) / 1000.0));
        // busiest two-leg pair
        long best = -1; int bi = 0, bj = 0;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (i != j && C1[i][j] > best) { best = C1[i][j]; bi = i; bj = j; }
        if (n > 1) sb.append("Largest off-diagonal two-leg count: ").append(codes.get(bi)).append(" -> ").append(codes.get(bj)).append(" = ").append(best).append('\n');
        // odd/even random correctness check with pure Strassen (cutoff 1)
        Random rng = new Random(7);
        sb.append("Random correctness check (pure Strassen, cutoff=1): ");
        int[] sizes = {1, 2, 3, 5, 7, 8, 13, 16, 17};
        for (int s : sizes) {
            long[][] X = MatrixOps.random(s, rng, 9), Y = MatrixOps.random(s, rng, 9);
            boolean ok = MatrixOps.equal(MatrixOps.classical(X, Y), MatrixOps.strassen(X, Y, 1));
            sb.append(s).append(ok ? ":ok " : ":FAIL ");
        }
        sb.append('\n');
        return sb.toString();
    }

    static int nextPow2(int n) {
        int p = 1;
        while (p < n) p <<= 1;
        return p;
    }

    private static String printMatrix(long[][] M, List<String> codes) {
        StringBuilder sb = new StringBuilder("      ");
        for (String c : codes) sb.append(String.format("%5s", c));
        sb.append('\n');
        for (int i = 0; i < M.length; i++) {
            sb.append(String.format("%5s ", codes.get(i)));
            for (int j = 0; j < M.length; j++) sb.append(String.format("%5d", M[i][j]));
            sb.append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ module G
    public static String perfectHash(int[] extraQueries) {
        PerfectHash ph = new PerfectHash(PerfectHash.RULE_IDS, 310L);
        StringBuilder sb = new StringBuilder("=== PERFECT_HASH (FKS) for the 20 crisis rule IDs ===\n");
        sb.append(ph.report());
        sb.append("  Present lookups: ");
        boolean allOk = true;
        for (int k : PerfectHash.RULE_IDS) allOk &= ph.contains(k);
        sb.append(allOk ? "all 20 rule IDs FOUND\n" : "ERROR: some rule ID not found\n");
        int[] absent = {100, 102, 108, 150, 200, 284, 0, 999};
        sb.append("  Absent lookups : ");
        for (int k : absent) sb.append(k).append(ph.contains(k) ? "=FOUND?! " : "=absent ");
        sb.append('\n');
        if (extraQueries != null && extraQueries.length > 0) {
            sb.append("  Your queries   : ");
            for (int k : extraQueries) sb.append(k).append(ph.contains(k) ? "=PRESENT " : "=absent ");
            sb.append('\n');
        }
        return sb.toString();
    }
}
