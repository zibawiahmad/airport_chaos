package airport;

/**
 * MODULE F - Classical O(N^3) and Strassen matrix multiplication (long entries).
 *
 * Strassen: pad both inputs with zeros to the next power of two P >= N, recurse on four
 * (P/2)x(P/2) blocks with SEVEN products M1..M7 instead of eight, then crop back to N x N.
 *   T(n) = 7T(n/2) + Theta(n^2)  =>  Theta(n^log2 7) ~ Theta(n^2.807)
 * RECURSION CUTOFF: when the block size is <= cutoff we switch to the classical triple loop,
 * because for small blocks the 18 extra additions/subtractions and array allocations cost more
 * than the one saved multiplication. cutoff = 1 means "pure" Strassen down to 1x1.
 */
public final class MatrixOps {
    public static final int DEFAULT_CUTOFF = 32;

    private MatrixOps() {}

    public static long[][] classical(long[][] A, long[][] B) {
        int n = A.length, m = B[0].length, k = B.length;
        long[][] C = new long[n][m];
        for (int i = 0; i < n; i++)
            for (int t = 0; t < k; t++) {
                long a = A[i][t];
                if (a == 0) continue;
                for (int j = 0; j < m; j++) C[i][j] += a * B[t][j];
            }
        return C;
    }

    public static long[][] strassen(long[][] A, long[][] B, int cutoff) {
        int n = A.length;
        if (n == 0) return new long[0][0];
        int p = 1;
        while (p < n) p <<= 1;
        long[][] Ap = pad(A, p), Bp = pad(B, p);
        Trace.log("Strassen: N=" + n + " padded to " + p + " (cutoff " + cutoff + ")");
        long[][] Cp = strassenRec(Ap, Bp, Math.max(1, cutoff));
        return crop(Cp, n);
    }

    private static long[][] strassenRec(long[][] A, long[][] B, int cutoff) {
        int n = A.length;
        if (n <= cutoff) return classical(A, B);
        int h = n / 2;
        long[][] A11 = sub(A, 0, 0, h), A12 = sub(A, 0, h, h), A21 = sub(A, h, 0, h), A22 = sub(A, h, h, h);
        long[][] B11 = sub(B, 0, 0, h), B12 = sub(B, 0, h, h), B21 = sub(B, h, 0, h), B22 = sub(B, h, h, h);

        long[][] M1 = strassenRec(add(A11, A22), add(B11, B22), cutoff);
        long[][] M2 = strassenRec(add(A21, A22), B11, cutoff);
        long[][] M3 = strassenRec(A11, minus(B12, B22), cutoff);
        long[][] M4 = strassenRec(A22, minus(B21, B11), cutoff);
        long[][] M5 = strassenRec(add(A11, A12), B22, cutoff);
        long[][] M6 = strassenRec(minus(A21, A11), add(B11, B12), cutoff);
        long[][] M7 = strassenRec(minus(A12, A22), add(B21, B22), cutoff);

        long[][] C = new long[n][n];
        for (int i = 0; i < h; i++)
            for (int j = 0; j < h; j++) {
                C[i][j] = M1[i][j] + M4[i][j] - M5[i][j] + M7[i][j];        // C11
                C[i][j + h] = M3[i][j] + M5[i][j];                         // C12
                C[i + h][j] = M2[i][j] + M4[i][j];                         // C21
                C[i + h][j + h] = M1[i][j] - M2[i][j] + M3[i][j] + M6[i][j]; // C22
            }
        return C;
    }

    private static long[][] sub(long[][] M, int r, int c, int h) {
        long[][] S = new long[h][h];
        for (int i = 0; i < h; i++) System.arraycopy(M[r + i], c, S[i], 0, h);
        return S;
    }

    private static long[][] add(long[][] X, long[][] Y) {
        int n = X.length;
        long[][] Z = new long[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) Z[i][j] = X[i][j] + Y[i][j];
        return Z;
    }

    private static long[][] minus(long[][] X, long[][] Y) {
        int n = X.length;
        long[][] Z = new long[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) Z[i][j] = X[i][j] - Y[i][j];
        return Z;
    }

    static long[][] pad(long[][] M, int p) {
        long[][] P = new long[p][p];
        for (int i = 0; i < M.length; i++) System.arraycopy(M[i], 0, P[i], 0, M[i].length);
        return P;
    }

    static long[][] crop(long[][] M, int n) {
        long[][] C = new long[n][n];
        for (int i = 0; i < n; i++) System.arraycopy(M[i], 0, C[i], 0, n);
        return C;
    }

    public static boolean equal(long[][] X, long[][] Y) {
        if (X.length != Y.length) return false;
        for (int i = 0; i < X.length; i++) {
            if (X[i].length != Y[i].length) return false;
            for (int j = 0; j < X[i].length; j++) if (X[i][j] != Y[i][j]) return false;
        }
        return true;
    }

    public static long[][] random(int n, java.util.Random rng, int maxVal) {
        long[][] M = new long[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) M[i][j] = rng.nextInt(2 * maxVal + 1) - maxVal;
        return M;
    }
}
