package airport;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * MODULE A - Flight registry: our own hash table with UNIVERSAL HASHING and OPEN ADDRESSING
 * (linear probing), tombstone deletion and rehashing. No java.util Map is used.
 *
 * 1) String -> integer encoding (deterministic, collision-aware):
 *        k(id) = ( sum_{i} c_i * BASE^(L-1-i) ) mod P        (Horner's rule)
 *    with BASE = 131, P = 1,000,000,007 (prime), c_i = UTF-16 code of character i.
 *    Two different IDs CAN map to the same k, so every lookup compares the full original
 *    String with equals() - an encoding collision can never cause a false match.
 *
 * 2) Universal hash function (Carter-Wegman family):
 *        h(k) = ((a*k + b) mod p) mod m
 *    p = 1,000,000,007 (prime, p > every k because k is already reduced mod p),
 *    a chosen uniformly in [1, p-1], b in [0, p-1] (from a seeded Random => deterministic runs),
 *    m = current table size. a*k < 10^18 fits in a signed 64-bit long, so no overflow.
 *
 * 3) Linear probing: probe sequence h, h+1, h+2, ... (mod m).
 *    Deletion writes a TOMBSTONE so later probe chains are not broken.
 *    Load factor alpha = (live + tombstones) / m is kept <= 0.5; when an insert would exceed it
 *    we REHASH: draw new (a,b), double m if live keys alone are large, and reinsert live keys
 *    (tombstones are discarded). Expected probes for linear probing:
 *        successful search ~ (1/2)(1 + 1/(1-alpha)),  unsuccessful ~ (1/2)(1 + 1/(1-alpha)^2).
 */
public class FlightHashTable {
    public static final long P = 1_000_000_007L;
    public static final long BASE = 131L;
    private static final Flight TOMBSTONE =
            new Flight("<TOMBSTONE>", "", "", "", "", 0, 1, 3, Flight.CANCELLED);

    private Flight[] slots;
    private int m;
    private int size;
    private int tombstones;
    private long a, b;
    private final Random rng;
    private final double maxLoad;
    private final boolean autoResize;

    // statistics
    public long insertCollisions;   // inserts whose home slot was already occupied
    public long insertProbes;
    public long lookupCount;
    public long lookupProbes;
    public int lastProbes;
    public int resizes;

    public FlightHashTable() {
        this(16, 0.5, true, 2026L);
    }

    public FlightHashTable(int initialCapacity, double maxLoad, boolean autoResize, long seed) {
        if (initialCapacity < 2) initialCapacity = 2;
        this.m = initialCapacity;
        this.maxLoad = maxLoad;
        this.autoResize = autoResize;
        this.rng = new Random(seed);
        this.slots = new Flight[m];
        chooseParameters();
    }

    private void chooseParameters() {
        a = 1 + (long) (rng.nextDouble() * (P - 1));      // 1 <= a <= p-1
        b = (long) (rng.nextDouble() * P);                // 0 <= b <= p-1
        if (a >= P) a = P - 1;
        if (b >= P) b = P - 1;
    }

    /** Polynomial (Horner) encoding of an alphanumeric ID into [0, P). */
    public static long encode(String id) {
        long k = 0;
        for (int i = 0; i < id.length(); i++) {
            k = (k * BASE + id.charAt(i)) % P;
        }
        return k;
    }

    public int hash(String id) {
        long k = encode(id);
        return (int) (((a * k + b) % P) % m);
    }

    /** @return true if inserted; false if the ID already exists (duplicate). */
    public boolean insert(Flight f) {
        if (autoResize && (size + tombstones + 1) > maxLoad * m) {
            int newM = (size + 1) > (maxLoad * m) / 2 ? m * 2 : m;   // only grow if live keys need it
            rehash(newM);
        }
        insertCalls++;
        int home = hash(f.id);
        int i = home;
        int firstTomb = -1;
        int probes = 0;
        StringBuilder path = Trace.on ? new StringBuilder() : null;
        if (slots[home] != null) insertCollisions++;
        while (probes < m) {
            probes++;
            Flight s = slots[i];
            if (path != null) path.append(i).append(s == null ? "(empty) " : s == TOMBSTONE ? "(tomb) " : "(" + s.id + ") ");
            if (s == null) break;
            if (s == TOMBSTONE) {
                if (firstTomb < 0) firstTomb = i;
            } else if (s.id.equals(f.id)) {
                lastProbes = probes;
                insertProbes += probes;
                Trace.log("hash INSERT " + f.id + " k=" + encode(f.id) + " home=" + home + " probes: " + path + "-> DUPLICATE");
                return false;
            }
            i = (i + 1) % m;
        }
        int target;
        if (firstTomb >= 0) {
            target = firstTomb;
            tombstones--;
        } else if (slots[i] == null) {
            target = i;
        } else {
            throw new IllegalStateException("hash table full (autoResize disabled)");
        }
        slots[target] = f;
        size++;
        lastProbes = probes;
        insertProbes += probes;
        Trace.log("hash INSERT " + f.id + " k=" + encode(f.id) + " home=" + home + " probes: " + path + "-> slot " + target);
        return true;
    }

    private int findIndex(String id) {
        int home = hash(id);
        int i = home;
        int probes = 0;
        StringBuilder path = Trace.on ? new StringBuilder() : null;
        while (probes < m) {
            probes++;
            Flight s = slots[i];
            if (path != null) path.append(i).append(s == null ? "(empty) " : s == TOMBSTONE ? "(tomb) " : "(" + s.id + ") ");
            if (s == null) break;
            if (s != TOMBSTONE && s.id.equals(id)) {   // full-string comparison
                lastProbes = probes;
                lookupCount++;
                lookupProbes += probes;
                Trace.log("hash FIND " + id + " home=" + home + " probes: " + path + "-> found at " + i);
                return i;
            }
            i = (i + 1) % m;
        }
        lastProbes = probes;
        lookupCount++;
        lookupProbes += probes;
        Trace.log("hash FIND " + id + " home=" + home + " probes: " + path + "-> NOT FOUND");
        return -1;
    }

    public Flight get(String id) {
        int i = findIndex(id);
        return i < 0 ? null : slots[i];
    }

    public boolean contains(String id) {
        return findIndex(id) >= 0;
    }

    /** Deletes by writing a tombstone. @return removed flight or null. */
    public Flight remove(String id) {
        int i = findIndex(id);
        if (i < 0) return null;
        Flight f = slots[i];
        slots[i] = TOMBSTONE;
        size--;
        tombstones++;
        Trace.log("hash DELETE " + id + " slot " + i + " -> TOMBSTONE");
        return f;
    }

    private void rehash(int newM) {
        Flight[] old = slots;
        Trace.log("hash REHASH m " + m + " -> " + newM + " (live=" + size + ", tombstones=" + tombstones + ")");
        m = newM;
        slots = new Flight[m];
        size = 0;
        tombstones = 0;
        resizes++;
        chooseParameters();
        boolean t = Trace.on;
        Trace.on = false;               // don't flood the trace with re-inserts
        for (Flight f : old) {
            if (f != null && f != TOMBSTONE) {
                int i = hash(f.id);
                while (slots[i] != null) i = (i + 1) % m;
                slots[i] = f;
                size++;
            }
        }
        Trace.on = t;
    }

    public List<Flight> values() {
        List<Flight> out = new ArrayList<>();
        for (Flight f : slots) if (f != null && f != TOMBSTONE) out.add(f);
        return out;
    }

    public int size() { return size; }
    public int capacity() { return m; }
    public int tombstones() { return tombstones; }
    public double loadFactor() { return (double) (size + tombstones) / m; }
    public long getA() { return a; }
    public long getB() { return b; }

    /** Length of the longest run of consecutive occupied (live or tombstone) slots: primary clustering. */
    public int longestCluster() {
        int best = 0, run = 0;
        for (int pass = 0; pass < 2; pass++) {          // two passes handle wrap-around
            for (Flight s : slots) {
                if (s != null) { run++; if (run > best) best = Math.min(run, m); } else run = 0;
            }
        }
        return best;
    }

    public String statsString() {
        return String.format(
                "Hash registry: n=%d  m=%d  tombstones=%d  load=%.3f  p=%d  a=%d  b=%d%n" +
                "  insert collisions=%d  avg insert probes=%.3f  lookups=%d  avg lookup probes=%.3f  resizes=%d  longest cluster=%d",
                size, m, tombstones, loadFactor(), P, a, b, insertCollisions,
                insertCalls == 0 ? 0.0 : (double) insertProbes / insertCalls,
                lookupCount, lookupCount == 0 ? 0.0 : (double) lookupProbes / lookupCount, resizes, longestCluster());
    }

    public long insertCalls = 0;

    public void resetLookupStats() {
        lookupCount = 0;
        lookupProbes = 0;
    }
}
