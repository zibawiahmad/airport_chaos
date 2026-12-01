package airport;

import java.util.Random;

/**
 * MODULE G - Static perfect hashing, two-level FKS (Fredman-Komlos-Szemeredi) scheme.
 *
 * Level 1: n keys into m = n buckets with universal h(k) = ((a*k + b) mod p) mod m.
 *          Re-choose (a,b) until sum_j s_j^2 <= 4n  (s_j = keys in bucket j). With a universal
 *          family E[sum s_j^2] < 2n, so by Markov each attempt succeeds with prob >= 1/2.
 * Level 2: bucket j gets its own table of size m_j = s_j^2 and its own universal (a_j,b_j);
 *          re-choose until the bucket has NO collision. With m_j = s_j^2 the probability of any
 *          collision is < 1/2, so the expected number of attempts is < 2.
 * Result: worst-case O(1) lookup (two hash evaluations + one comparison), O(n) expected space.
 */
public class PerfectHash {
    public static final long P = 1_000_000_007L;   // prime > every key
    public static final int[] RULE_IDS = {101, 107, 113, 127, 131, 149, 157, 163, 173, 181,
            193, 211, 223, 227, 239, 251, 263, 269, 277, 283};

    private final int n, m;
    private long a, b;
    private final long[] a2, b2;
    private final int[] size2;          // m_j = s_j^2
    private final long[][] table;       // -1 = empty
    private final int[] bucketCount;    // s_j
    public int level1Attempts;
    public int level2Attempts;

    public PerfectHash(int[] keys, long seed) {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] < 0) throw new IllegalArgumentException("keys must be non-negative");
            for (int j = 0; j < i; j++)
                if (keys[i] == keys[j]) throw new IllegalArgumentException("duplicate key " + keys[i]);
        }
        Random rng = new Random(seed);
        n = keys.length;
        m = Math.max(1, n);
        bucketCount = new int[m];
        // ---- level 1
        while (true) {
            level1Attempts++;
            a = 1 + (long) (rng.nextDouble() * (P - 1));
            b = (long) (rng.nextDouble() * P);
            for (int j = 0; j < m; j++) bucketCount[j] = 0;
            for (int k : keys) bucketCount[h(a, b, m, k)]++;
            long sumSq = 0;
            for (int s : bucketCount) sumSq += (long) s * s;
            Trace.log("FKS level-1 attempt " + level1Attempts + ": a=" + a + " b=" + b + " sum s^2=" + sumSq + " (limit " + 4 * n + ")");
            if (sumSq <= 4L * n) break;
        }
        // group keys per bucket (plain arrays)
        int[][] bucketKeys = new int[m][];
        int[] fill = new int[m];
        for (int j = 0; j < m; j++) bucketKeys[j] = new int[bucketCount[j]];
        for (int k : keys) { int j = h(a, b, m, k); bucketKeys[j][fill[j]++] = k; }
        // ---- level 2
        a2 = new long[m];
        b2 = new long[m];
        size2 = new int[m];
        table = new long[m][];
        for (int j = 0; j < m; j++) {
            int s = bucketCount[j];
            size2[j] = s * s;
            table[j] = new long[size2[j]];
            if (s == 0) continue;
            int attempts = 0;
            while (true) {
                attempts++;
                level2Attempts++;
                a2[j] = 1 + (long) (rng.nextDouble() * (P - 1));
                b2[j] = (long) (rng.nextDouble() * P);
                for (int t = 0; t < size2[j]; t++) table[j][t] = -1;
                boolean ok = true;
                for (int k : bucketKeys[j]) {
                    int slot = h(a2[j], b2[j], size2[j], k);
                    if (table[j][slot] != -1) { ok = false; break; }
                    table[j][slot] = k;
                }
                if (ok) break;
            }
            Trace.log("FKS bucket " + j + ": s=" + s + " table size " + size2[j] + " collision-free after " + attempts + " attempt(s)");
        }
    }

    private static int h(long a, long b, int m, long k) {
        return (int) (((a * k + b) % P) % m);
    }

    public boolean contains(int key) {
        if (key < 0) return false;
        int j = h(a, b, m, key);
        if (size2[j] == 0) {
            Trace.log("FKS lookup " + key + ": bucket " + j + " is empty -> ABSENT");
            return false;
        }
        int slot = h(a2[j], b2[j], size2[j], key);
        boolean found = table[j][slot] == key;
        Trace.log("FKS lookup " + key + ": bucket " + j + " slot " + slot + " holds " + table[j][slot] + " -> " + (found ? "PRESENT" : "ABSENT"));
        return found;
    }

    public int totalSecondLevelSlots() {
        int t = 0;
        for (int s : size2) t += s;
        return t;
    }

    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("FKS perfect hash: n=%d keys, level-1 m=%d, p=%d, a=%d, b=%d%n", n, m, P, a, b));
        sb.append(String.format("  level-1 attempts=%d, level-2 attempts (all buckets)=%d%n", level1Attempts, level2Attempts));
        sb.append("  bucket sizes s_j: ");
        long sumSq = 0;
        for (int j = 0; j < m; j++) { sb.append(bucketCount[j]).append(j + 1 < m ? "," : ""); sumSq += (long) bucketCount[j] * bucketCount[j]; }
        sb.append(String.format("%n  storage: %d level-1 slots + %d level-2 slots (= sum s_j^2 = %d <= 4n = %d) = %d key slots,%n",
                m, totalSecondLevelSlots(), sumSq, 4 * n, m + totalSecondLevelSlots()));
        sb.append(String.format("           plus %d (a_j,b_j) parameter pairs; vs. n = %d keys%n", m, n));
        for (int j = 0; j < m; j++) {
            if (bucketCount[j] == 0) continue;
            sb.append(String.format("  bucket %2d (s=%d, size=%d, a=%d, b=%d): ", j, bucketCount[j], size2[j], a2[j], b2[j]));
            for (int t = 0; t < size2[j]; t++) sb.append(table[j][t] < 0 ? "." : String.valueOf(table[j][t])).append(' ');
            sb.append('\n');
        }
        return sb.toString();
    }
}
