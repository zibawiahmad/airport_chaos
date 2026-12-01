package airport;

/**
 * MODULE E - Divide-and-conquer maximum subarray (CLRS 4.1) + O(n^2) reference.
 *
 * Recurrence: T(n) = 2T(n/2) + Theta(n)  (two halves + linear crossing scan)
 *             => Theta(n log n) by the Master Theorem (case 2, a = 2, b = 2, f(n) = n).
 *
 * Deterministic tie rule (used by BOTH algorithms so they return the identical triple):
 *   larger sum wins; on equal sum the SHORTER range wins; then the smaller low index.
 *   (Disruption loads are >= 0, so without "shorter wins" the answer would absorb useless
 *   zero buckets; with it we get the tight window.)
 * All-zero array: max sum = 0 and both algorithms return [0,0] (the first bucket, length 1);
 * the caller reports this as "no disruption". Empty array: returns low = high = -1, sum = 0.
 */
public final class MaxSubarray {
    private MaxSubarray() {}

    public static final class Result {
        public final int low, high;
        public final long sum;

        public Result(int low, int high, long sum) {
            this.low = low; this.high = high; this.sum = sum;
        }

        boolean betterThan(Result o) {
            if (sum != o.sum) return sum > o.sum;
            int len = high - low, olen = o.high - o.low;
            if (len != olen) return len < olen;
            return low < o.low;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Result)) return false;
            Result r = (Result) o;
            return low == r.low && high == r.high && sum == r.sum;
        }

        @Override
        public int hashCode() { return (int) (low * 31 + high * 17 + sum); }

        @Override
        public String toString() { return "[" + low + ".." + high + "] sum=" + sum; }
    }

    public static Result divideAndConquer(long[] a) {
        if (a.length == 0) return new Result(-1, -1, 0);
        return dc(a, 0, a.length - 1);
    }

    private static Result dc(long[] a, int lo, int hi) {
        if (lo == hi) return new Result(lo, hi, a[lo]);
        int mid = (lo + hi) >>> 1;
        Result left = dc(a, lo, mid);
        Result right = dc(a, mid + 1, hi);
        Result cross = crossing(a, lo, mid, hi);
        Result best = left;
        if (cross.betterThan(best)) best = cross;
        if (right.betterThan(best)) best = right;
        return best;
    }

    /** Best subarray that contains both a[mid] and a[mid+1]. */
    private static Result crossing(long[] a, int lo, int mid, int hi) {
        long sum = 0, bestLeft = Long.MIN_VALUE;
        int maxLeft = mid;
        for (int i = mid; i >= lo; i--) {
            sum += a[i];
            if (sum > bestLeft) { bestLeft = sum; maxLeft = i; }    // ">": ties keep the start closest to mid (shorter)
        }
        sum = 0;
        long bestRight = Long.MIN_VALUE;
        int maxRight = mid + 1;
        for (int j = mid + 1; j <= hi; j++) {
            sum += a[j];
            if (sum > bestRight) { bestRight = sum; maxRight = j; }  // ">": ties keep the shorter end
        }
        return new Result(maxLeft, maxRight, bestLeft + bestRight);
    }

    /** O(n^2) reference: try every (i, j) and keep the best under the same tie rule. */
    public static Result bruteForce(long[] a) {
        if (a.length == 0) return new Result(-1, -1, 0);
        Result best = null;
        for (int i = 0; i < a.length; i++) {
            long sum = 0;
            for (int j = i; j < a.length; j++) {
                sum += a[j];
                Result r = new Result(i, j, sum);
                if (best == null || r.betterThan(best)) best = r;
            }
        }
        return best;
    }
}
