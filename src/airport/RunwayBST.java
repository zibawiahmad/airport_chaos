package airport;

import java.util.ArrayList;
import java.util.List;

/**
 * MODULE B - Runway scheduler: one UNBALANCED binary search tree per runway.
 *
 * Key  = (start_time, flight_id)  compared lexicographically (start first, then id).
 * Node = key + end_time + reference to the Flight object stored in the hash registry.
 *
 * All operations are ITERATIVE (no recursion), so a degenerate tree built from sorted
 * keys (height = n) cannot overflow the Java call stack.
 *
 * INVARIANT (conflict-free schedule): the active flights of one runway never overlap, so if
 * they are listed in key order, end_i <= start_{i+1}. Therefore, to test a proposed interval
 * [s, e) we only need two neighbours:
 *   - the PREDECESSOR P = largest key < (s, "")        -> conflict iff P.end > s
 *   - the SUCCESSOR   S = smallest key >= (s, any id)   -> conflict iff S.start < e
 *   (and further successors while their start < e, to list every conflicting flight).
 * Every flight earlier than P ends <= P.start < s, so it cannot overlap; every flight after
 * the first non-overlapping successor starts >= e. Each neighbour query costs O(h), where
 * h = tree height: about O(log n) for random insertion order, O(n) worst case (sorted input).
 */
public class RunwayBST {

    public static final class Node {
        long start;
        String id;
        long end;
        Flight flight;
        Node left, right;

        Node(Flight f) {
            this.start = f.start;
            this.id = f.id;
            this.end = f.end;
            this.flight = f;
        }
    }

    public final String runway;
    private Node root;
    private int size;
    public long lastPathLength;   // nodes visited by the last search (for benchmarks / trace)

    public RunwayBST(String runway) {
        this.runway = runway;
    }

    static int compare(long s1, String id1, long s2, String id2) {
        if (s1 != s2) return s1 < s2 ? -1 : 1;
        return id1.compareTo(id2);
    }

    private static String nodeLabel(Node n) {
        return n.id + "@" + TimeUtil.formatHM(n.start);
    }

    // ---------------------------------------------------------------- insert
    /** @return false if the exact key (start,id) already exists. */
    public boolean insert(Flight f) {
        Node z = new Node(f);
        Node parent = null, cur = root;
        StringBuilder path = Trace.on ? new StringBuilder() : null;
        int c = 0;
        while (cur != null) {
            parent = cur;
            if (path != null) path.append(nodeLabel(cur)).append(" -> ");
            c = compare(z.start, z.id, cur.start, cur.id);
            if (c == 0) return false;
            cur = c < 0 ? cur.left : cur.right;
        }
        if (parent == null) root = z;
        else if (c < 0) parent.left = z;
        else parent.right = z;
        size++;
        Trace.log("BST[" + runway + "] INSERT " + nodeLabel(z) + " path: " + (path == null ? "" : path) + "(new leaf)");
        return true;
    }

    // ---------------------------------------------------------------- search
    public Node search(long start, String id) {
        Node cur = root;
        long steps = 0;
        StringBuilder path = Trace.on ? new StringBuilder() : null;
        while (cur != null) {
            steps++;
            if (path != null) path.append(nodeLabel(cur)).append(" -> ");
            int c = compare(start, id, cur.start, cur.id);
            if (c == 0) break;
            cur = c < 0 ? cur.left : cur.right;
        }
        lastPathLength = steps;
        Trace.log("BST[" + runway + "] SEARCH " + id + "@" + TimeUtil.formatHM(start) + " path: "
                + (path == null ? "" : path) + (cur == null ? "NOT FOUND" : "FOUND"));
        return cur;
    }

    // ---------------------------------------------------------------- delete
    /**
     * Standard BST deletion. Cases: leaf, one child (splice), two children (copy the inorder
     * successor = minimum of the right subtree into this node, then delete that successor,
     * which has no left child).
     */
    public boolean delete(long start, String id) {
        Node parent = null, z = root;
        while (z != null) {
            int c = compare(start, id, z.start, z.id);
            if (c == 0) break;
            parent = z;
            z = c < 0 ? z.left : z.right;
        }
        if (z == null) return false;
        Node target = z, targetParent = parent;
        if (z.left != null && z.right != null) {
            Node yp = z, y = z.right;
            while (y.left != null) { yp = y; y = y.left; }
            Trace.log("BST[" + runway + "] DELETE " + nodeLabel(z) + " has two children -> replace with successor " + nodeLabel(y));
            z.start = y.start; z.id = y.id; z.end = y.end; z.flight = y.flight;
            target = y;
            targetParent = yp;
        } else {
            Trace.log("BST[" + runway + "] DELETE " + nodeLabel(z) + (z.left == null && z.right == null ? " (leaf)" : " (one child)"));
        }
        Node child = target.left != null ? target.left : target.right;
        if (targetParent == null) root = child;
        else if (targetParent.left == target) targetParent.left = child;
        else targetParent.right = child;
        size--;
        return true;
    }

    // ------------------------------------------------- predecessor / successor
    /** Largest key strictly smaller than (start,id). The key itself need not be in the tree. */
    public Node predecessor(long start, String id) {
        Node cur = root, best = null;
        while (cur != null) {
            if (compare(cur.start, cur.id, start, id) < 0) { best = cur; cur = cur.right; }
            else cur = cur.left;
        }
        return best;
    }

    /** Smallest key strictly greater than (start,id). */
    public Node successor(long start, String id) {
        Node cur = root, best = null;
        while (cur != null) {
            if (compare(cur.start, cur.id, start, id) > 0) { best = cur; cur = cur.left; }
            else cur = cur.right;
        }
        return best;
    }

    // ---------------------------------------------------------------- listing
    public List<Flight> inorder() {
        List<Flight> out = new ArrayList<>(size);
        List<Node> stack = new ArrayList<>();
        Node cur = root;
        while (cur != null || !stack.isEmpty()) {
            while (cur != null) { stack.add(cur); cur = cur.left; }
            Node n = stack.remove(stack.size() - 1);
            out.add(n.flight);
            cur = n.right;
        }
        return out;
    }

    /** All flights whose START lies in [lo, hi), in key order, pruning subtrees outside the range. */
    public List<Flight> rangeByStart(long lo, long hi) {
        List<Flight> out = new ArrayList<>();
        List<Node> stack = new ArrayList<>();
        Node cur = root;
        while (cur != null || !stack.isEmpty()) {
            while (cur != null) {
                if (cur.start >= lo) { stack.add(cur); cur = cur.left; }
                else cur = cur.right;               // cur and its left subtree start before lo
            }
            if (stack.isEmpty()) break;
            Node n = stack.remove(stack.size() - 1);
            if (n.start >= hi) break;               // everything after is >= hi
            out.add(n.flight);
            cur = n.right;
        }
        return out;
    }

    // ------------------------------------------------------- conflict detection
    /** Every active flight on this runway overlapping [s, e), ignoring excludeId (may be null). */
    public List<Flight> conflicts(long s, long e, String excludeId) {
        List<Flight> out = new ArrayList<>();
        Node pred = predecessor(s, "");                 // "" sorts before every real id
        Node succ = successor(s, "");
        Trace.log("BST[" + runway + "] CHECK [" + TimeUtil.formatHM(s) + "," + TimeUtil.formatHM(e) + ") predecessor="
                + (pred == null ? "none" : nodeLabel(pred) + " ends " + TimeUtil.formatHM(pred.end))
                + " successor=" + (succ == null ? "none" : nodeLabel(succ)));
        if (pred != null && pred.end > s && !pred.id.equals(excludeId)) out.add(pred.flight);
        Node n = succ;
        while (n != null && n.start < e) {
            if (!n.id.equals(excludeId)) out.add(n.flight);
            n = successor(n.start, n.id);
        }
        return out;
    }

    // ---------------------------------------------------------------- metrics
    public int size() { return size; }

    public int height() {
        if (root == null) return 0;
        int h = 0;
        List<Node> level = new ArrayList<>();
        level.add(root);
        while (!level.isEmpty()) {
            h++;
            List<Node> next = new ArrayList<>();
            for (Node n : level) {
                if (n.left != null) next.add(n.left);
                if (n.right != null) next.add(n.right);
            }
            level = next;
        }
        return h;
    }

    public String rootLabel() {
        return root == null ? "(empty)" : nodeLabel(root);
    }

    /** Verifies key order and the non-overlap invariant. @return null if OK, else a message. */
    public String checkInvariant() {
        List<Flight> list = inorder();
        for (int i = 1; i < list.size(); i++) {
            Flight p = list.get(i - 1), q = list.get(i);
            if (compare(p.start, p.id, q.start, q.id) >= 0) return "key order broken at " + q.id;
            if (p.end > q.start) return "overlap " + p.id + " / " + q.id;
        }
        return null;
    }
}
