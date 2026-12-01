package airport;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Core engine: owns the hash registry (MODULE A) and one BST per runway (MODULE B), and
 * implements every mutation so that the two structures always stay synchronized:
 *
 *   ACTIVE flight (SCHEDULED or DELAYED)  <=>  in the registry AND in its runway BST
 *   CANCELLED flight                      <=>  in the registry only
 *
 * Crisis recovery (MODULE C) lives here too.
 */
public class AirportSystem {
    public static final int STEP_MINUTES = 5;
    public static final int MAX_DELAY_MINUTES = 120;

    private FlightHashTable registry = new FlightHashTable();
    private final List<Flight> loadOrder = new ArrayList<>();      // deterministic iteration order
    private final List<RunwayBST> runways = new ArrayList<>();     // kept sorted by name (few runways)
    private final List<long[]> closureTimes = new ArrayList<>();   // {start, end}
    private final List<String> closureRunways = new ArrayList<>();
    public String loadedFile = null;

    // ===================================================================== structures
    public static final class Change {
        public final Flight flight;
        public final long oldStart, oldEnd, newStart, newEnd;
        public final String oldStatus, newStatus, note;

        Change(Flight f, long oldStart, long oldEnd, String oldStatus, String note) {
            this.flight = f;
            this.oldStart = oldStart; this.oldEnd = oldEnd; this.oldStatus = oldStatus;
            this.newStart = f.start; this.newEnd = f.end; this.newStatus = f.status;
            this.note = note;
        }
    }

    public static final class CrisisReport {
        public final String title;
        public final List<Change> changes = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
        public int affected, delayed, cancelled;
        public long totalDelayMinutes;

        CrisisReport(String title) { this.title = title; }

        public String format() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== ").append(title).append(" ===\n");
            for (String n : notes) sb.append("  ").append(n).append('\n');
            if (!changes.isEmpty()) {
                sb.append(String.format("  %-9s %-3s %-4s %-17s %-17s %-10s %-10s %6s  %s%n",
                        "FLIGHT", "PRI", "RWY", "OLD [start-end)", "NEW [start-end)", "OLD STAT", "NEW STAT", "DELAY", "NOTE"));
                for (Change c : changes) {
                    String newTimes = Flight.CANCELLED.equals(c.newStatus) ? "--" :
                            TimeUtil.formatHM(c.newStart) + "-" + TimeUtil.formatHM(c.newEnd);
                    String delay = Flight.CANCELLED.equals(c.newStatus) ? "-" : String.valueOf(c.newStart - c.flight.originalStart);
                    sb.append(String.format("  %-9s %-3d %-4s %-17s %-17s %-10s %-10s %6s  %s%n",
                            c.flight.id, c.flight.priority, c.flight.runway,
                            TimeUtil.format(c.oldStart).substring(5) + "-" + TimeUtil.formatHM(c.oldEnd),
                            newTimes.equals("--") ? "--" : TimeUtil.format(c.newStart).substring(5, 11) + newTimes,
                            c.oldStatus, c.newStatus, delay, c.note == null ? "" : c.note));
                }
            }
            sb.append(String.format("  TOTALS: affected=%d  delayed=%d  cancelled=%d  total delay minutes=%d%n",
                    affected, delayed, cancelled, totalDelayMinutes));
            return sb.toString();
        }
    }

    public static final class LoadReport {
        public int rowsRead, loaded, rejected;
        public final List<String> errors = new ArrayList<>();

        public String format() {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("LOAD: rows=%d loaded=%d rejected=%d%n", rowsRead, loaded, rejected));
            int show = Math.min(15, errors.size());
            for (int i = 0; i < show; i++) sb.append("  ERROR ").append(errors.get(i)).append('\n');
            if (errors.size() > show) sb.append("  ... ").append(errors.size() - show).append(" more errors\n");
            return sb.toString();
        }
    }

    public static final class EmergencyResult {
        public final List<Flight> conflicts = new ArrayList<>();
        public boolean closureConflict;
        public long requestedStart, requestedEnd;
        public long offeredStart = -1, offeredEnd = -1;
        public boolean inserted;
        public Flight flight;
        public String error;
    }

    // ===================================================================== load / reset
    public void reset() {
        registry = new FlightHashTable();
        loadOrder.clear();
        runways.clear();
        closureTimes.clear();
        closureRunways.clear();
        loadedFile = null;
    }

    public LoadReport load(String path) throws IOException {
        reset();
        LoadReport rep = new LoadReport();
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String header = br.readLine();
            if (header == null) throw new IOException("empty file");
            header = header.replace("\uFEFF", "").trim();
            String expected = "flight_id,airline,origin,destination,runway,start_time,end_time,priority,status";
            if (!header.replace(" ", "").equalsIgnoreCase(expected))
                throw new IOException("unexpected header: " + header + " (expected " + expected + ")");
            String line;
            int lineNo = 1;
            while ((line = br.readLine()) != null) {
                lineNo++;
                if (line.trim().isEmpty()) continue;
                rep.rowsRead++;
                try {
                    Flight f = parseRow(line);
                    String err = addInternal(f);
                    if (err != null) throw new IllegalArgumentException(err);
                    rep.loaded++;
                } catch (IllegalArgumentException e) {
                    rep.rejected++;
                    rep.errors.add("line " + lineNo + ": " + e.getMessage());
                }
            }
        }
        loadedFile = path;
        return rep;
    }

    public static Flight parseRow(String line) {
        String[] p = line.split(",", -1);
        if (p.length != 9) throw new IllegalArgumentException("expected 9 fields, got " + p.length);
        for (int i = 0; i < p.length; i++) p[i] = p[i].trim();
        String status = p[8].isEmpty() ? Flight.SCHEDULED : p[8].toUpperCase();
        return makeFlight(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], status);
    }

    /** Validates every field; throws IllegalArgumentException with a readable message. */
    public static Flight makeFlight(String id, String airline, String origin, String dest, String runway,
                                    String start, String end, String priority, String status) {
        if (!id.matches("[A-Za-z0-9]+")) throw new IllegalArgumentException("invalid flight_id '" + id + "'");
        if (airline.isEmpty()) throw new IllegalArgumentException(id + ": empty airline");
        if (origin.isEmpty() || dest.isEmpty()) throw new IllegalArgumentException(id + ": empty origin/destination");
        if (!runway.matches("R[0-9]+")) throw new IllegalArgumentException(id + ": invalid runway '" + runway + "'");
        long s = TimeUtil.parse(start), e = TimeUtil.parse(end);
        if (s >= e) throw new IllegalArgumentException(id + ": start_time must be before end_time");
        int pr;
        try { pr = Integer.parseInt(priority); } catch (NumberFormatException ex) { pr = -1; }
        if (pr < 1 || pr > 3) throw new IllegalArgumentException(id + ": priority must be 1, 2 or 3 (got '" + priority + "')");
        if (!status.equals(Flight.SCHEDULED) && !status.equals(Flight.DELAYED) && !status.equals(Flight.CANCELLED))
            throw new IllegalArgumentException(id + ": invalid status '" + status + "'");
        return new Flight(id, airline, origin, dest, runway, s, e, pr, status);
    }

    // ===================================================================== runways
    public RunwayBST runway(String name) {
        for (RunwayBST t : runways) if (t.runway.equals(name)) return t;
        return null;
    }

    private RunwayBST runwayOrCreate(String name) {
        RunwayBST t = runway(name);
        if (t != null) return t;
        t = new RunwayBST(name);
        int i = 0;   // keep the list sorted by (length, name) so R2 < R10
        while (i < runways.size() && compareRunway(runways.get(i).runway, name) < 0) i++;
        runways.add(i, t);
        return t;
    }

    private static int compareRunway(String a, String b) {
        if (a.length() != b.length()) return a.length() - b.length();
        return a.compareTo(b);
    }

    public List<RunwayBST> runways() { return runways; }
    public FlightHashTable registry() { return registry; }
    public List<Flight> allFlights() { return loadOrder; }

    // ===================================================================== conflict checks
    /** Flights on the runway overlapping [s,e) (excluding excludeId). */
    public List<Flight> conflicts(String rwy, long s, long e, String excludeId) {
        RunwayBST t = runway(rwy);
        return t == null ? new ArrayList<Flight>() : t.conflicts(s, e, excludeId);
    }

    /** Does [s,e) intersect a recorded closure of this runway? */
    public boolean closureConflict(String rwy, long s, long e) {
        for (int i = 0; i < closureRunways.size(); i++) {
            long[] c = closureTimes.get(i);
            if (closureRunways.get(i).equals(rwy) && s < c[1] && e > c[0]) return true;
        }
        return false;
    }

    private boolean slotFree(String rwy, long s, long e, String excludeId) {
        return !closureConflict(rwy, s, e) && conflicts(rwy, s, e, excludeId).isEmpty();
    }

    // ===================================================================== basic commands
    private String addInternal(Flight f) {
        if (registry.get(f.id) != null) return "duplicate flight_id " + f.id;
        if (f.isActive()) {
            RunwayBST t = runwayOrCreate(f.runway);
            if (closureConflict(f.runway, f.start, f.end))
                return f.id + " overlaps a runway closure on " + f.runway;
            List<Flight> c = t.conflicts(f.start, f.end, null);
            if (!c.isEmpty()) return f.id + " conflicts on " + f.runway + " with " + ids(c);
            registry.insert(f);
            t.insert(f);
        } else {
            runwayOrCreate(f.runway);
            registry.insert(f);
        }
        loadOrder.add(f);
        return null;
    }

    /** @return null on success, else an error message. */
    public String add(Flight f) {
        return addInternal(f);
    }

    public Flight find(String id) {
        return registry.get(id);
    }

    public Change cancel(String id) {
        Flight f = registry.get(id);
        if (f == null) throw new IllegalArgumentException("flight " + id + " not found");
        if (!f.isActive()) throw new IllegalArgumentException("flight " + id + " is already CANCELLED");
        long os = f.start, oe = f.end;
        String ost = f.status;
        runway(f.runway).delete(f.start, f.id);
        f.status = Flight.CANCELLED;
        return new Change(f, os, oe, ost, "cancelled by command");
    }

    /**
     * Moves a flight to [newStart, newEnd) on its own runway (duration preserved when newEnd < 0).
     * @return the change, or throws with the conflicting IDs.
     */
    public Change reschedule(String id, long newStart, long newEnd) {
        Flight f = registry.get(id);
        if (f == null) throw new IllegalArgumentException("flight " + id + " not found");
        if (!f.isActive()) throw new IllegalArgumentException("flight " + id + " is CANCELLED and cannot be rescheduled");
        if (newEnd < 0) newEnd = newStart + f.duration();
        if (newStart >= newEnd) throw new IllegalArgumentException("start must be before end");
        if (closureConflict(f.runway, newStart, newEnd))
            throw new IllegalArgumentException("new slot overlaps a closure of " + f.runway);
        List<Flight> c = conflicts(f.runway, newStart, newEnd, f.id);
        if (!c.isEmpty()) throw new IllegalArgumentException("conflict on " + f.runway + " with " + ids(c) + " - not moved");
        long os = f.start, oe = f.end;
        String ost = f.status;
        RunwayBST t = runway(f.runway);
        t.delete(f.start, f.id);          // remove with OLD key, mutate, re-insert with NEW key
        f.start = newStart;
        f.end = newEnd;
        f.status = newStart > f.originalStart ? Flight.DELAYED : Flight.SCHEDULED;
        t.insert(f);
        return new Change(f, os, oe, ost, "rescheduled by command");
    }

    /** Hard delete (used for tests / tombstone demo): removes from registry and BST. */
    public Flight delete(String id) {
        Flight f = registry.get(id);
        if (f == null) throw new IllegalArgumentException("flight " + id + " not found");
        if (f.isActive()) runway(f.runway).delete(f.start, f.id);
        registry.remove(id);
        loadOrder.remove(f);
        return f;
    }

    // ===================================================================== crisis scenarios
    /** Scenario A: RUNWAY_CLOSURE runway [cs, ce). */
    public CrisisReport runwayClosure(String rwy, long cs, long ce) {
        if (cs >= ce) throw new IllegalArgumentException("closure start must be before end");
        RunwayBST t = runway(rwy);
        if (t == null) throw new IllegalArgumentException("unknown runway " + rwy);
        CrisisReport rep = new CrisisReport("RUNWAY_CLOSURE " + rwy + " [" + TimeUtil.format(cs) + ", " + TimeUtil.format(ce) + ")");

        // 1) affected = active flights on rwy whose occupancy intersects [cs, ce):
        //    the predecessor of (cs,"") if it is still running at cs, plus every start in [cs, ce).
        List<Flight> affected = new ArrayList<>();
        RunwayBST.Node pred = t.predecessor(cs, "");
        if (pred != null && pred.end > cs) affected.add(pred.flight);
        affected.addAll(t.rangeByStart(cs, ce));
        rep.affected = affected.size();
        rep.notes.add("Affected IDs (" + affected.size() + "): " + ids(affected));

        // 2) take them off the runway and record the closure so nothing can use [cs, ce)
        for (Flight f : affected) t.delete(f.start, f.id);
        closureRunways.add(rwy);
        closureTimes.add(new long[]{cs, ce});

        // 3) deterministic order: priority, original start, flight_id
        Sorting.mergeSort(affected, Sorting.RECOVERY_ORDER);
        rep.notes.add("Processing order: " + ids(affected));

        // 4) greedy: earliest conflict-free start >= ce in 5-minute steps, delay <= 120 min
        for (Flight f : affected) recover(f, t, ce, rep);
        return rep;
    }

    private void recover(Flight f, RunwayBST t, long earliest, CrisisReport rep) {
        long os = f.start, oe = f.end;
        String ost = f.status;
        long dur = f.duration();
        long candidate = earliest;
        int tries = 0;
        while (candidate - f.originalStart <= MAX_DELAY_MINUTES) {
            tries++;
            if (slotFree(f.runway, candidate, candidate + dur, f.id)) {
                f.start = candidate;
                f.end = candidate + dur;
                f.status = candidate > f.originalStart ? Flight.DELAYED : Flight.SCHEDULED;
                t.insert(f);
                long d = f.start - f.originalStart;
                rep.delayed++;
                rep.totalDelayMinutes += d;
                rep.changes.add(new Change(f, os, oe, ost, "moved after " + tries + " candidate slot(s)"));
                return;
            }
            candidate += STEP_MINUTES;
        }
        f.status = Flight.CANCELLED;          // already removed from the BST; stays in registry
        rep.cancelled++;
        rep.changes.add(new Change(f, os, oe, ost, "no slot within " + MAX_DELAY_MINUTES + " min (" + tries + " tried)"));
    }

    /** Scenario B: EMERGENCY_INSERT. Never moves existing flights. */
    public EmergencyResult emergencyInsert(Flight req, boolean acceptOffer) {
        EmergencyResult r = new EmergencyResult();
        r.requestedStart = req.start;
        r.requestedEnd = req.end;
        if (registry.get(req.id) != null) { r.error = "duplicate flight_id " + req.id; return r; }
        r.conflicts.addAll(conflicts(req.runway, req.start, req.end, null));
        r.closureConflict = closureConflict(req.runway, req.start, req.end);
        long dur = req.end - req.start;
        if (r.conflicts.isEmpty() && !r.closureConflict) {
            r.offeredStart = req.start;
            r.offeredEnd = req.end;
        } else {
            long cand = req.start + STEP_MINUTES;
            long limit = req.start + 14L * 24 * 60;          // search up to two weeks ahead
            while (cand <= limit && !slotFree(req.runway, cand, cand + dur, null)) cand += STEP_MINUTES;
            if (cand <= limit) { r.offeredStart = cand; r.offeredEnd = cand + dur; }
        }
        boolean free = r.conflicts.isEmpty() && !r.closureConflict;
        if (free || (acceptOffer && r.offeredStart >= 0)) {
            Flight f = new Flight(req.id, req.airline, req.origin, req.destination, req.runway,
                    r.offeredStart, r.offeredEnd, req.priority, Flight.SCHEDULED);
            String err = addInternal(f);
            if (err != null) { r.error = err; return r; }
            r.inserted = true;
            r.flight = f;
        }
        return r;
    }

    /** Scenario C: MASS_CANCEL every active flight whose CURRENT start is in [s, e), all runways. */
    public CrisisReport massCancel(long s, long e) {
        if (s >= e) throw new IllegalArgumentException("window start must be before end");
        CrisisReport rep = new CrisisReport("MASS_CANCEL [" + TimeUtil.format(s) + ", " + TimeUtil.format(e) + ") all runways");
        for (RunwayBST t : runways) {
            List<Flight> hit = t.rangeByStart(s, e);
            for (Flight f : hit) {
                long os = f.start, oe = f.end;
                String ost = f.status;
                t.delete(f.start, f.id);
                f.status = Flight.CANCELLED;
                rep.changes.add(new Change(f, os, oe, ost, "start in window"));
                rep.cancelled++;
            }
        }
        rep.affected = rep.cancelled;
        rep.notes.add("Cancelled IDs (" + rep.cancelled + "): " + ids(changeFlights(rep.changes)));
        return rep;
    }

    // ===================================================================== consistency + stats
    /** @return null if registry and BSTs agree and all BST invariants hold, else first problem found. */
    public String checkConsistency() {
        int active = 0;
        for (Flight f : loadOrder) {
            if (registry.get(f.id) != f) return "registry missing " + f.id;
            RunwayBST t = runway(f.runway);
            RunwayBST.Node n = t == null ? null : t.search(f.start, f.id);
            if (f.isActive()) {
                active++;
                if (n == null || n.flight != f) return "active flight " + f.id + " not in BST " + f.runway;
                if (n.end != f.end) return "BST end_time stale for " + f.id;
            } else if (n != null) {
                return "cancelled flight " + f.id + " still in BST";
            }
        }
        int inTrees = 0;
        for (RunwayBST t : runways) {
            inTrees += t.size();
            String bad = t.checkInvariant();
            if (bad != null) return "runway " + t.runway + ": " + bad;
        }
        if (inTrees != active) return "BST sizes (" + inTrees + ") != active flights (" + active + ")";
        if (registry.size() != loadOrder.size()) return "registry size mismatch";
        return null;
    }

    public String stats() {
        int sched = 0, del = 0, can = 0;
        long totalDelay = 0;
        for (Flight f : loadOrder) {
            if (Flight.SCHEDULED.equals(f.status)) sched++;
            else if (Flight.DELAYED.equals(f.status)) { del++; totalDelay += f.delayMinutes(); }
            else can++;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== STATS ").append(loadedFile == null ? "(nothing loaded)" : loadedFile).append(" ===\n");
        sb.append(String.format("Flights in registry: %d  (SCHEDULED=%d, DELAYED=%d, CANCELLED=%d)  total delay=%d min%n",
                loadOrder.size(), sched, del, can, totalDelay));
        for (RunwayBST t : runways) {
            sb.append(String.format("  Runway %-4s active=%4d  BST height=%3d  root=%s%n", t.runway, t.size(), t.height(), t.rootLabel()));
        }
        if (!closureRunways.isEmpty()) {
            for (int i = 0; i < closureRunways.size(); i++)
                sb.append("  Closure: ").append(closureRunways.get(i)).append(" [")
                        .append(TimeUtil.format(closureTimes.get(i)[0])).append(", ")
                        .append(TimeUtil.format(closureTimes.get(i)[1])).append(")\n");
        }
        sb.append(registry.statsString()).append('\n');
        boolean t = Trace.on;
        Trace.on = false;
        long before = registry.lookupCount, beforeP = registry.lookupProbes;
        String c = checkConsistency();
        registry.lookupCount = before;           // don't let the self-check pollute lookup stats
        registry.lookupProbes = beforeP;
        Trace.on = t;
        sb.append("Registry/BST consistency: ").append(c == null ? "OK" : "BROKEN - " + c).append('\n');
        return sb.toString();
    }

    // ===================================================================== helpers
    public static String ids(List<Flight> list) {
        if (list.isEmpty()) return "(none)";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i).id);
        }
        return sb.toString();
    }

    private static List<Flight> changeFlights(List<Change> ch) {
        List<Flight> out = new ArrayList<>();
        for (Change c : ch) out.add(c.flight);
        return out;
    }

    /** Midnight of the earliest ORIGINAL start = the official simulation date. */
    public long simulationDay() {
        long min = Long.MAX_VALUE;
        for (Flight f : loadOrder) min = Math.min(min, f.originalStart);
        return min == Long.MAX_VALUE ? 0 : TimeUtil.dayStart(min);
    }
}
