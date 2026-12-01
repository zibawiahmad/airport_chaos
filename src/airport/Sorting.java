package airport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * MODULE D - Non-comparison sorting (no library sort is called anywhere in this project).
 *
 *  - countingSortByPriority : stable counting sort, keys in [minP, maxP] (1..3 in the official data). O(n + k).
 *  - radixSortById          : stable CHARACTER-based LSD radix sort on the original flight_id strings.
 *                             Gives the EXACT lexicographic (String.compareTo) order. O(L * (n + sigma)).
 *  - radixSortNumericKey    : stable LSD radix sort (base 256, 8 passes max) on a 64-bit
 *                             non-negative integer key derived from flight_id (see numericKey).
 *                             Order is labelled "numeric-key order"; equal keys (possible collisions)
 *                             are then tie-broken by the exact character radix sort => collision-safe.
 *  - mergeSort              : our own O(n log n) comparison sort, used (1) for the multi-key
 *                             recovery order and (2) as the comparison-sort baseline in benchmarks.
 *
 * LOWER BOUND: any comparison sort is a binary decision tree with >= n! leaves, so its height is
 * >= log2(n!) = Omega(n log n). Counting/radix sort never compare two keys; they use the key
 * VALUE as an array index, so they are outside the decision-tree model and run in O(n + k)
 * / O(d(n + k)), linear when k and d are bounded.
 */
public final class Sorting {
    private Sorting() {}

    // ------------------------------------------------------------- counting sort
    public static Flight[] countingSortByPriority(List<Flight> in) {
        int n = in.size();
        Flight[] out = new Flight[n];
        if (n == 0) return out;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (Flight f : in) { min = Math.min(min, f.priority); max = Math.max(max, f.priority); }
        int k = max - min + 1;
        int[] count = new int[k + 1];
        for (Flight f : in) count[f.priority - min + 1]++;          // histogram (shifted by 1)
        Trace.log("counting sort histogram (priority " + min + ".." + max + "): " + histogramString(count, min));
        for (int i = 1; i <= k; i++) count[i] += count[i - 1];      // count[v] = first output index of value v
        for (Flight f : in) out[count[f.priority - min]++] = f;     // left-to-right scan => STABLE
        return out;
    }

    private static String histogramString(int[] count, int min) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < count.length; i++) sb.append("p").append(min + i - 1).append('=').append(count[i]).append(' ');
        return sb.toString().trim();
    }

    // ------------------------------------------------- character LSD radix sort
    /** Exact lexicographic order of the original IDs (shorter prefix first, like String.compareTo). */
    public static Flight[] radixSortById(Flight[] in) {
        int n = in.length;
        Flight[] a = in.clone();
        if (n <= 1) return a;
        int maxLen = 0, maxChar = 0;
        for (Flight f : a) {
            maxLen = Math.max(maxLen, f.id.length());
            for (int i = 0; i < f.id.length(); i++) maxChar = Math.max(maxChar, f.id.charAt(i));
        }
        int sigma = maxChar + 2;                 // digit 0 = "no character" (pads short IDs), c -> c+1
        Flight[] b = new Flight[n];
        for (int pos = maxLen - 1; pos >= 0; pos--) {
            int[] count = new int[sigma + 1];
            for (Flight f : a) count[digit(f.id, pos) + 1]++;
            for (int i = 1; i <= sigma; i++) count[i] += count[i - 1];
            for (Flight f : a) b[count[digit(f.id, pos)]++] = f;
            Flight[] t = a; a = b; b = t;
            if (Trace.on) Trace.log("radix(char) pass on position " + pos + ": " + preview(a));
        }
        return a;
    }

    private static int digit(String s, int pos) {
        return pos < s.length() ? s.charAt(pos) + 1 : 0;
    }

    // --------------------------------------------------- numeric-key LSD radix
    /**
     * Deterministic non-negative key: base-37 value of the first 12 characters, right-padded,
     * with ' '(pad)=0, '0'..'9'=1..10, letters (case-insensitive)=11..36, any other char=36.
     * 37^12 < 2^63, so the key always fits in a non-negative long. Distinct IDs can share a
     * key (case differences, IDs longer than 12 chars, symbols) -> handled by the tie strategy.
     */
    public static long numericKey(String id) {
        long k = 0;
        for (int i = 0; i < 12; i++) {
            int d = 0;
            if (i < id.length()) {
                char c = id.charAt(i);
                if (c >= '0' && c <= '9') d = 1 + (c - '0');
                else if (c >= 'A' && c <= 'Z') d = 11 + (c - 'A');
                else if (c >= 'a' && c <= 'z') d = 11 + (c - 'a');
                else d = 36;
            }
            k = k * 37 + d;
        }
        return k;
    }

    public static Flight[] radixSortNumericKey(Flight[] in) {
        int n = in.length;
        Flight[] a = in.clone();
        if (n <= 1) return a;
        long[] key = new long[n];
        long maxKey = 0;
        for (int i = 0; i < n; i++) { key[i] = numericKey(a[i].id); maxKey = Math.max(maxKey, key[i]); }
        Flight[] b = new Flight[n];
        long[] kb = new long[n];
        int passes = 0;
        for (int shift = 0; shift < 64 && (maxKey >>> shift) > 0; shift += 8) {
            int[] count = new int[257];
            for (int i = 0; i < n; i++) count[(int) ((key[i] >>> shift) & 0xFF) + 1]++;
            for (int i = 1; i <= 256; i++) count[i] += count[i - 1];
            for (int i = 0; i < n; i++) {
                int d = (int) ((key[i] >>> shift) & 0xFF);
                int pos = count[d]++;
                b[pos] = a[i];
                kb[pos] = key[i];
            }
            Flight[] t = a; a = b; b = t;
            long[] tk = key; key = kb; kb = tk;
            passes++;
            if (Trace.on) Trace.log("radix(numeric) pass " + passes + " (byte " + (shift / 8) + "): " + preview(a));
        }
        // Collision-safe tie strategy: any run of equal numeric keys is re-sorted by the exact
        // character radix sort (runs are tiny or empty in practice).
        int i = 0;
        while (i < n) {
            int j = i + 1;
            while (j < n && key[j] == key[i]) j++;
            if (j - i > 1) {
                Flight[] run = new Flight[j - i];
                System.arraycopy(a, i, run, 0, j - i);
                Flight[] sortedRun = radixSortById(run);
                System.arraycopy(sortedRun, 0, a, i, j - i);
                Trace.log("numeric-key tie run of " + (j - i) + " IDs re-sorted by characters");
            }
            i = j;
        }
        return a;
    }

    // --------------------------------------------------------------- merge sort
    /** Our own stable top-down merge sort (comparison based, O(n log n)). */
    public static <T> void mergeSort(T[] a, Comparator<? super T> cmp) {
        if (a.length < 2) return;
        @SuppressWarnings("unchecked")
        T[] tmp = (T[]) new Object[a.length];
        // bottom-up to avoid deep recursion
        for (int width = 1; width < a.length; width *= 2) {
            for (int lo = 0; lo < a.length - width; lo += 2 * width) {
                int mid = lo + width, hi = Math.min(lo + 2 * width, a.length);
                int i = lo, j = mid, k = lo;
                while (i < mid && j < hi) tmp[k++] = cmp.compare(a[j], a[i]) < 0 ? a[j++] : a[i++]; // ties take left => stable
                while (i < mid) tmp[k++] = a[i++];
                while (j < hi) tmp[k++] = a[j++];
                System.arraycopy(tmp, lo, a, lo, hi - lo);
            }
        }
    }

    public static <T> void mergeSort(List<T> list, Comparator<? super T> cmp) {
        @SuppressWarnings("unchecked")
        T[] arr = (T[]) list.toArray();
        mergeSort(arr, cmp);
        for (int i = 0; i < arr.length; i++) list.set(i, arr[i]);
    }

    /** Recovery order: priority asc, then ORIGINAL start asc, then flight_id lexicographic. */
    public static final Comparator<Flight> RECOVERY_ORDER = new Comparator<Flight>() {
        @Override
        public int compare(Flight x, Flight y) {
            if (x.priority != y.priority) return Integer.compare(x.priority, y.priority);
            if (x.originalStart != y.originalStart) return Long.compare(x.originalStart, y.originalStart);
            return x.id.compareTo(y.id);
        }
    };

    public static String preview(Flight[] a) {
        StringBuilder sb = new StringBuilder();
        int show = Math.min(6, a.length);
        for (int i = 0; i < show; i++) sb.append(a[i].id).append(' ');
        if (a.length > show) sb.append("...");
        return sb.toString();
    }

    public static List<String> sortedUnique(List<String> items) {
        // dedupe + sort strings via our merge sort (used for airport codes / runway names)
        String[] arr = items.toArray(new String[0]);
        mergeSort(arr, Comparator.naturalOrder());
        List<String> out = new ArrayList<>();
        for (String s : arr) if (out.isEmpty() || !out.get(out.size() - 1).equals(s)) out.add(s);
        return out;
    }
}
