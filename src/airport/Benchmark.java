package airport;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Comparator;
import java.util.Random;

/**
 * BENCHMARK suite (synthetic data, fixed seeds => reproducible sizes; timings depend on machine).
 * Every measurement is the MEDIAN of REPEATS runs after one warm-up run.
 * Results are printed and also written to results/benchmarks.csv.
 */
public final class Benchmark {
    private static final int REPEATS = 5;
    private static final String[] AIRLINES = {"AA", "DL", "UA", "WN", "B6", "AS", "NK", "F9", "AC", "BA"};
    private static PrintWriter csv;

    private Benchmark() {}

    interface Task { void run(); }

    private static double medianMs(Task t) {
        t.run(); // warm-up (JIT)
        double[] times = new double[REPEATS];
        for (int r = 0; r < REPEATS; r++) {
            long s = System.nanoTime();
            t.run();
            times[r] = (System.nanoTime() - s) / 1e6;
        }
        // insertion sort of 5 numbers (tiny; no library sort)
        for (int i = 1; i < times.length; i++) {
            double x = times[i]; int j = i - 1;
            while (j >= 0 && times[j] > x) { times[j + 1] = times[j]; j--; }
            times[j + 1] = x;
        }
        return times[REPEATS / 2];
    }

    static Flight[] syntheticFlights(int n, long seed) {
        Random rng = new Random(seed);
        Flight[] out = new Flight[n];
        for (int i = 0; i < n; i++) {
            String id = AIRLINES[rng.nextInt(AIRLINES.length)] + (100000 + i);   // unique
            long s = 29_000_000L + i * 5L;
            out[i] = new Flight(id, id.substring(0, 2), "AAA", "BBB", "R1", s, s + 5, 1 + rng.nextInt(3), Flight.SCHEDULED);
        }
        for (int i = n - 1; i > 0; i--) {   // Fisher-Yates shuffle
            int j = rng.nextInt(i + 1);
            Flight t = out[i]; out[i] = out[j]; out[j] = t;
        }
        return out;
    }

    private static void row(String experiment, String variant, int n, double ms, String extra) {
        String line = String.format("%-22s %-28s n=%-8d %10.3f ms  %s", experiment, variant, n, ms, extra);
        System.out.println(line);
        if (csv != null) csv.println(experiment + "," + variant + "," + n + "," + String.format("%.4f", ms) + "," + extra.replace(",", ";"));
    }

    public static void runAll(String which) {
        try {
            new java.io.File("results").mkdirs();
            csv = new PrintWriter(new FileWriter("results/benchmarks.csv"));
            csv.println("experiment,variant,n,median_ms,notes");
        } catch (IOException e) {
            csv = null;
        }
        boolean wasTrace = Trace.on;
        Trace.on = false;
        System.out.println("=== BENCHMARK (median of " + REPEATS + " runs after warm-up) ===");
        System.out.println("Environment: Java " + System.getProperty("java.version") + ", " + System.getProperty("os.name") + " "
                + System.getProperty("os.arch") + ", " + Runtime.getRuntime().availableProcessors() + " cores, max heap "
                + Runtime.getRuntime().maxMemory() / (1024 * 1024) + " MB");
        String w = which == null ? "ALL" : which.toUpperCase();
        if (w.equals("ALL") || w.equals("HASH")) hashBench();
        if (w.equals("ALL") || w.equals("BST")) bstBench();
        if (w.equals("ALL") || w.equals("SORT")) sortBench();
        if (w.equals("ALL") || w.equals("MATRIX")) matrixBench();
        if (csv != null) { csv.close(); System.out.println("(results written to results/benchmarks.csv)"); }
        Trace.on = wasTrace;
    }

    // ---------------------------------------------------------------- hashing
    static void hashBench() {
        System.out.println("\n-- Hash lookups vs load factor (m = 65536 fixed, no resize, linear probing) --");
        int m = 65536;
        double[] alphas = {0.25, 0.50, 0.75, 0.90};
        for (double alpha : alphas) {
            int n = (int) (alpha * m);
            Flight[] fl = syntheticFlights(n, 11);
            FlightHashTable h = new FlightHashTable(m, 1.0, false, 99);
            for (Flight f : fl) h.insert(f);
            final String[] hits = new String[n];
            final String[] misses = new String[n];
            for (int i = 0; i < n; i++) { hits[i] = fl[i].id; misses[i] = "ZZ" + (900000 + i); }
            h.resetLookupStats();
            for (String s : hits) h.get(s);
            double hitProbes = (double) h.lookupProbes / h.lookupCount;
            h.resetLookupStats();
            for (String s : misses) h.get(s);
            double missProbes = (double) h.lookupProbes / h.lookupCount;
            double ms1 = medianMs(() -> { for (String s : hits) h.get(s); });
            double ms2 = medianMs(() -> { for (String s : misses) h.get(s); });
            double thHit = 0.5 * (1 + 1 / (1 - alpha)), thMiss = 0.5 * (1 + 1 / ((1 - alpha) * (1 - alpha)));
            row("hash_lookup_hit", String.format("alpha=%.2f", alpha), n, ms1,
                    String.format("avg probes %.2f (theory %.2f), %.1f ns/op", hitProbes, thHit, ms1 * 1e6 / n));
            row("hash_lookup_miss", String.format("alpha=%.2f", alpha), n, ms2,
                    String.format("avg probes %.2f (theory %.2f), %.1f ns/op", missProbes, thMiss, ms2 * 1e6 / n));
        }
    }

    // ---------------------------------------------------------------- BST
    static void bstBench() {
        System.out.println("\n-- BST insertion/search: shuffled vs sorted keys (unbalanced BST) --");
        int[] sizes = {1000, 2000, 4000, 8000};
        for (int n : sizes) {
            Flight[] shuffled = syntheticFlights(n, 5);
            Flight[] sorted = shuffled.clone();
            Sorting.mergeSort(sorted, new Comparator<Flight>() {
                public int compare(Flight a, Flight b) { return Long.compare(a.start, b.start); }
            });
            for (int v = 0; v < 2; v++) {
                final Flight[] keys = v == 0 ? shuffled : sorted;
                String name = v == 0 ? "shuffled" : "sorted";
                double insMs = medianMs(() -> { RunwayBST t = new RunwayBST("B"); for (Flight f : keys) t.insert(f); });
                final RunwayBST t = new RunwayBST("B");
                for (Flight f : keys) t.insert(f);
                long path = 0;
                for (Flight f : shuffled) { t.search(f.start, f.id); path += t.lastPathLength; }
                double srMs = medianMs(() -> { for (Flight f : shuffled) t.search(f.start, f.id); });
                row("bst_insert", name, n, insMs, "height " + t.height() + " (log2 n = " + String.format("%.1f", Math.log(n) / Math.log(2)) + ")");
                row("bst_search", name, n, srMs, String.format("avg path %.1f nodes", (double) path / n));
            }
        }
    }

    // ---------------------------------------------------------------- sorting
    static void sortBench() {
        System.out.println("\n-- Counting/radix sort vs our merge sort (comparison baseline) --");
        int[] sizes = {10_000, 100_000, 500_000};
        for (int n : sizes) {
            final Flight[] data = syntheticFlights(n, 21);
            final java.util.List<Flight> list = java.util.Arrays.asList(data);
            double c = medianMs(() -> Sorting.countingSortByPriority(list));
            double mp = medianMs(() -> { Flight[] a = data.clone(); Sorting.mergeSort(a, new Comparator<Flight>() {
                public int compare(Flight x, Flight y) { return Integer.compare(x.priority, y.priority); } }); });
            double rc = medianMs(() -> Sorting.radixSortById(data));
            double rn = medianMs(() -> Sorting.radixSortNumericKey(data));
            double mi = medianMs(() -> { Flight[] a = data.clone(); Sorting.mergeSort(a, new Comparator<Flight>() {
                public int compare(Flight x, Flight y) { return x.id.compareTo(y.id); } }); });
            row("sort_priority", "counting sort", n, c, "O(n+k), k=3");
            row("sort_priority", "merge sort", n, mp, "O(n log n)");
            row("sort_id", "radix (characters)", n, rc, "O(L(n+sigma))");
            row("sort_id", "radix (numeric key)", n, rn, "8-bit digits");
            row("sort_id", "merge sort", n, mi, "O(n log n) string compares");
        }
    }

    // ---------------------------------------------------------------- matrices
    static void matrixBench() {
        System.out.println("\n-- Classical vs Strassen matrix multiplication --");
        int[] sizes = {16, 32, 64, 100, 128, 256};
        Random rng = new Random(3);
        for (int n : sizes) {
            final long[][] A = MatrixOps.random(n, rng, 9), B = MatrixOps.random(n, rng, 9);
            double cl = medianMs(() -> MatrixOps.classical(A, B));
            row("matmul", "classical", n, cl, "O(n^3)");
            int[] cutoffs = n <= 64 ? new int[]{1, 16, 64} : new int[]{16, 64};
            for (int cut : cutoffs) {
                double st = medianMs(() -> MatrixOps.strassen(A, B, cut));
                boolean ok = MatrixOps.equal(MatrixOps.classical(A, B), MatrixOps.strassen(A, B, cut));
                row("matmul", "strassen cutoff=" + cut, n, st, "padded " + Analysis.nextPow2(n) + (ok ? ", correct" : ", WRONG"));
            }
        }
    }
}
