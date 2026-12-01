package airport;

/** Global TRACE switch: when on, algorithms print their internal steps (probes, BST paths, sort passes). */
public final class Trace {
    public static boolean on = false;

    private Trace() {}

    public static void log(String msg) {
        if (on) System.out.println("  [TRACE] " + msg);
    }
}
