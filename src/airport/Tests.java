package airport;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Automated test suite (no external framework needed): java -cp out airport.Main --test
 * Uses the official CSV at data/airport_flights.csv plus small hand-made inputs.
 */
public final class Tests {
    static final String CSV = "data/airport_flights.csv";
    private static int passed, failed;

    private Tests() {}

    static final class Fail extends RuntimeException { Fail(String m) { super(m); } }

    static void check(boolean cond, String msg) { if (!cond) throw new Fail(msg); }

    interface T { void run() throws Exception; }

    static void test(String name, T t) {
        boolean tr = Trace.on;
        Trace.on = false;
        try {
            t.run();
            passed++;
            System.out.println("  PASS  " + name);
        } catch (Throwable e) {
            failed++;
            System.out.println("  FAIL  " + name + " -> " + e);
        }
        Trace.on = tr;
    }

    static long t(String s) { return TimeUtil.parse(s); }

    static AirportSystem fresh() throws IOException {
        AirportSystem s = new AirportSystem();
        AirportSystem.LoadReport r = s.load(CSV);
        check(r.rejected == 0, "official CSV should load cleanly: " + r.errors);
        return s;
    }

    static File tempCsv(String... rows) throws IOException {
        File f = File.createTempFile("flights", ".csv");
        f.deleteOnExit();
        try (PrintWriter w = new PrintWriter(new FileWriter(f))) {
            w.println("flight_id,airline,origin,destination,runway,start_time,end_time,priority,status");
            for (String r : rows) w.println(r);
        }
        return f;
    }

    static Flight fl(String id, String rwy, String s, String e, int p) {
        return new Flight(id, "XX", "AAA", "BBB", rwy, t(s), t(e), p, Flight.SCHEDULED);
    }

    public static boolean runAll() {
        passed = failed = 0;
        System.out.println("=== AUTOMATED TESTS ===");

        test("01 CSV parsing: official file = 1000 flights, 200 per runway", () -> {
            AirportSystem s = fresh();
            check(s.allFlights().size() == 1000, "expected 1000 flights");
            check(s.runways().size() == 5, "expected 5 runways");
            for (RunwayBST r : s.runways()) check(r.size() == 200, r.runway + " has " + r.size());
            Flight f = s.find("B610505");
            check(f != null && f.runway.equals("R3") && f.priority == 3 && f.duration() == 5, "first row parsed wrong");
        });

        test("02 duplicate IDs rejected (CSV + ADD)", () -> {
            File f = tempCsv("AA1,AA,JFK,BOS,R1,2026-11-27 09:00,2026-11-27 09:05,1,SCHEDULED",
                             "AA1,AA,JFK,BOS,R2,2026-11-27 10:00,2026-11-27 10:05,1,SCHEDULED",
                             "aa1,AA,JFK,BOS,R2,2026-11-27 10:00,2026-11-27 10:05,1,SCHEDULED");
            AirportSystem s = new AirportSystem();
            AirportSystem.LoadReport r = s.load(f.getPath());
            check(r.loaded == 2 && r.rejected == 1, "case-sensitive duplicates: loaded=" + r.loaded + " rejected=" + r.rejected);
            check(s.add(fl("AA1", "R3", "2026-11-27 12:00", "2026-11-27 12:05", 2)) != null, "ADD duplicate must fail");
        });

        test("03 malformed timestamps / bad fields rejected", () -> {
            String[] bad = {"2026-13-01 10:00", "2026-02-30 10:00", "2026-11-27 9:00", "2026/11/27 09:00", "2026-11-27 24:00", "garbage", ""};
            for (String b : bad) {
                boolean threw = false;
                try { TimeUtil.parse(b); } catch (IllegalArgumentException e) { threw = true; }
                check(threw, "should reject '" + b + "'");
            }
            File f = tempCsv("X1,AA,JFK,BOS,R1,2026-11-27 09:00,2026-11-27 09:05,1,SCHEDULED",
                             "X2,AA,JFK,BOS,R1,2026-11-27 9:10,2026-11-27 09:15,1,SCHEDULED",
                             "X3,AA,JFK,BOS,R1,2026-11-27 09:20,2026-11-27 09:20,1,SCHEDULED",
                             "X4,AA,JFK,BOS,R1,2026-11-27 09:30,2026-11-27 09:35,7,SCHEDULED",
                             "X5,AA,JFK,BOS,R9X,2026-11-27 09:30,2026-11-27 09:35,1,SCHEDULED",
                             "X6,AA,JFK,BOS,R1,2026-11-27 09:40,2026-11-27 09:45,1");
            AirportSystem s = new AirportSystem();
            AirportSystem.LoadReport r = s.load(f.getPath());
            check(r.loaded == 1 && r.rejected == 5, "loaded=" + r.loaded + " rejected=" + r.rejected + " " + r.errors);
        });

        test("04 hash: collisions, tombstones, rehash/resize", () -> {
            FlightHashTable full = new FlightHashTable(8, 1.0, false, 1);
            for (int i = 0; i < 8; i++) check(full.insert(fl("K" + i, "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1)), "insert");
            check(full.insertCollisions > 0, "8 keys in 8 slots must collide");
            for (int i = 0; i < 8; i++) check(full.get("K" + i) != null, "lookup after collisions");
            check(full.get("NOPE") == null, "missing id");

            FlightHashTable h = new FlightHashTable(4, 0.5, true, 7);
            for (int i = 0; i < 300; i++) h.insert(fl("ID" + i, "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1));
            check(h.resizes >= 6 && h.loadFactor() <= 0.5, "resizes=" + h.resizes + " load=" + h.loadFactor());
            for (int i = 0; i < 300; i += 3) check(h.remove("ID" + i) != null, "remove");
            check(h.tombstones() == 100 && h.size() == 200, "tombstones=" + h.tombstones());
            for (int i = 0; i < 300; i++) check((h.get("ID" + i) != null) == (i % 3 != 0), "lookup across tombstones " + i);
            check(h.remove("ID0") == null, "double delete");
            check(h.insert(fl("ID0", "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1)), "reinsert after delete");
            check(!h.insert(fl("ID1", "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1)), "duplicate past tombstones");
            check(FlightHashTable.encode("AB") == ('A' * 131 + 'B') % FlightHashTable.P, "encoding formula");
        });

        test("05 BST root deletion (two children) + leaf/one-child", () -> {
            RunwayBST b = new RunwayBST("RX");
            int[] mins = {50, 30, 70, 20, 40, 60, 80};
            for (int m : mins) b.insert(new Flight("F" + m, "XX", "A", "B", "RX", 29_000_000L + m, 29_000_000L + m + 5, 1, Flight.SCHEDULED));
            check(b.rootLabel().startsWith("F50"), "root should be F50");
            check(b.delete(29_000_050L, "F50"), "delete root");
            check(b.rootLabel().startsWith("F60"), "root replaced by successor F60, got " + b.rootLabel());
            check(b.size() == 6 && b.checkInvariant() == null, "order after root delete");
            check(b.delete(29_000_020L, "F20") && b.delete(29_000_070L, "F70"), "leaf + one-child delete");
            List<Flight> io = b.inorder();
            String seq = "";
            for (Flight f : io) seq += f.id + " ";
            check(seq.equals("F30 F40 F60 F80 "), "inorder " + seq);
            check(!b.delete(29_000_999L, "F999"), "delete missing");
        });

        test("06 predecessor / successor / range search", () -> {
            AirportSystem s = fresh();
            RunwayBST r1 = s.runway("R1");
            RunwayBST.Node p = r1.predecessor(t("2026-11-27 09:00"), "");
            RunwayBST.Node q = r1.successor(t("2026-11-27 09:00"), "");
            check(p != null && p.flight.id.equals("F910078"), "pred of 09:00 on R1 should be F910078 (08:59)");
            check(q != null && q.flight.id.equals("BA10079"), "succ of 09:00 on R1 should be BA10079 (09:06)");
            List<Flight> rng = r1.rangeByStart(t("2026-11-27 09:00"), t("2026-11-27 10:00"));
            int brute = 0;
            for (Flight f : s.allFlights()) if (f.runway.equals("R1") && f.start >= t("2026-11-27 09:00") && f.start < t("2026-11-27 10:00")) brute++;
            check(rng.size() == brute, "range " + rng.size() + " vs brute " + brute);
            for (int i = 1; i < rng.size(); i++) check(rng.get(i - 1).start <= rng.get(i).start, "range sorted");
        });

        test("07 exact-boundary non-overlap [s,e) and cross-runway independence", () -> {
            AirportSystem s = new AirportSystem();
            check(s.add(fl("A1", "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1)) == null, "add A1");
            check(s.add(fl("A2", "R1", "2026-11-27 09:05", "2026-11-27 09:10", 1)) == null, "touching at 09:05 is OK");
            check(s.add(fl("A0", "R1", "2026-11-27 08:55", "2026-11-27 09:00", 1)) == null, "ending at 09:00 is OK");
            check(s.add(fl("A3", "R1", "2026-11-27 09:09", "2026-11-27 09:14", 1)) != null, "09:09 overlaps A2");
            check(s.add(fl("B1", "R2", "2026-11-27 09:00", "2026-11-27 09:05", 1)) == null, "other runway never conflicts");
            check(s.conflicts("R1", t("2026-11-27 08:58"), t("2026-11-27 09:07"), null).size() == 3, "spans 3 flights");
            check(s.checkConsistency() == null, "consistent");
        });

        test("08 conflict insertion refused, nothing changes", () -> {
            AirportSystem s = fresh();
            String err = s.add(fl("EM1", "R1", "2026-11-27 09:00", "2026-11-27 09:05", 1));
            check(err != null && err.contains("F910078"), "should conflict with F910078: " + err);
            check(s.find("EM1") == null && s.runway("R1").size() == 200, "registry/BST unchanged");
            boolean threw = false;
            try { s.reschedule("BA10079", t("2026-11-27 09:13"), -1); } catch (IllegalArgumentException e) { threw = true; }
            check(threw && s.find("BA10079").start == t("2026-11-27 09:06"), "conflicting reschedule rejected");
        });

        test("09 Scenario A RUNWAY_CLOSURE R1 09:00-11:00 (fresh load)", () -> {
            AirportSystem base = fresh();
            AirportSystem s = fresh();
            long cs = t("2026-11-27 09:00"), ce = t("2026-11-27 11:00");
            AirportSystem.CrisisReport r = s.runwayClosure("R1", cs, ce);
            int expectAffected = 0;
            for (Flight f : base.allFlights()) if (f.runway.equals("R1") && f.start < ce && f.end > cs) expectAffected++;
            check(r.affected == expectAffected && r.affected == r.delayed + r.cancelled, "affected counts");
            long total = 0;
            for (AirportSystem.Change c : r.changes) {
                Flight f = c.flight;
                if (f.status.equals(Flight.DELAYED)) {
                    check(f.start >= ce && f.delayMinutes() <= 120 && f.duration() == 5, "bad delay for " + f.id);
                    check((f.start - ce) % 5 == 0, "5-minute grid");
                    total += f.delayMinutes();
                } else check(f.status.equals(Flight.CANCELLED), "status");
            }
            check(total == r.totalDelayMinutes, "total delay");
            for (Flight f : s.runway("R1").inorder()) check(!(f.start < ce && f.end > cs), "R1 still used in closure by " + f.id);
            for (Flight f : base.allFlights()) {
                Flight g = s.find(f.id);
                boolean affected = f.runway.equals("R1") && f.start < ce && f.end > cs;
                if (!affected) check(g.start == f.start && g.status.equals(f.status), "unaffected flight moved: " + f.id);
            }
            check(s.checkConsistency() == null, "consistency " + s.checkConsistency());
        });

        test("10 Scenario B EMERGENCY_INSERT EM90001 R1 09:00 (fresh load)", () -> {
            AirportSystem s = fresh();
            Flight req = AirportSystem.makeFlight("EM90001", "EM", "JFK", "BOS", "R1", "2026-11-27 09:00", "2026-11-27 09:05", "1", Flight.SCHEDULED);
            AirportSystem.EmergencyResult r = s.emergencyInsert(req, false);
            check(!r.conflicts.isEmpty() && r.conflicts.get(0).id.equals("F910078"), "conflict with F910078");
            check(!r.inserted && s.find("EM90001") == null, "must not insert silently");
            check(r.offeredStart > req.start && (r.offeredStart - req.start) % 5 == 0, "offered later slot on 5-min grid");
            check(s.conflicts("R1", r.offeredStart, r.offeredEnd, null).isEmpty(), "offered slot is free");
            for (long c = req.start; c < r.offeredStart; c += 5)
                check(!s.conflicts("R1", c, c + 5, null).isEmpty(), "an earlier slot was free: " + TimeUtil.format(c));
            AirportSystem.EmergencyResult r2 = s.emergencyInsert(req, true);
            check(r2.inserted && s.find("EM90001").start == r.offeredStart && s.runway("R1").size() == 201, "insert at offer");
            check(s.checkConsistency() == null, "consistency");
        });

        test("11 Scenario C MASS_CANCEL 14:00-15:00 (fresh load)", () -> {
            AirportSystem s = fresh();
            long a = t("2026-11-27 14:00"), b = t("2026-11-27 15:00");
            int expect = 0;
            for (Flight f : s.allFlights()) if (f.start >= a && f.start < b) expect++;
            AirportSystem.CrisisReport r = s.massCancel(a, b);
            check(r.cancelled == expect && expect > 0, "cancelled " + r.cancelled + " expected " + expect);
            for (AirportSystem.Change c : r.changes) check(s.find(c.flight.id) != null && s.find(c.flight.id).status.equals(Flight.CANCELLED), "kept in registry as CANCELLED");
            for (RunwayBST t : s.runways()) check(t.rangeByStart(a, b).isEmpty(), "nothing left in window on " + t.runway);
            check(s.allFlights().size() == 1000, "registry keeps all records");
            check(s.checkConsistency() == null, "consistency");
        });

        test("12 fresh-load regression: each scenario then LOAD restores the original state", () -> {
            AirportSystem s = fresh();
            String before = s.stats();
            s.runwayClosure("R1", t("2026-11-27 09:00"), t("2026-11-27 11:00"));
            s.load(CSV);
            check(s.stats().replaceAll("lookups=\\d+.*", "").equals(before.replaceAll("lookups=\\d+.*", "")), "after A + LOAD");
            s.massCancel(t("2026-11-27 14:00"), t("2026-11-27 15:00"));
            s.load(CSV);
            check(s.closureConflict("R1", t("2026-11-27 09:30"), t("2026-11-27 09:35")) == false, "closures reset");
            AirportSystem.EmergencyResult r = s.emergencyInsert(AirportSystem.makeFlight("EM90001", "EM", "JFK", "BOS", "R1",
                    "2026-11-27 09:00", "2026-11-27 09:05", "1", Flight.SCHEDULED), false);
            check(!r.conflicts.isEmpty(), "B still conflicts after reload (A was not chained)");
        });

        test("13 sorting: counting sort stable, radix sorts exact", () -> {
            AirportSystem s = fresh();
            Flight[] cs = Sorting.countingSortByPriority(s.allFlights());
            check(CommandRunner.isStableByPriority(s.allFlights(), cs), "counting sort stable");
            Flight[] in = s.allFlights().toArray(new Flight[0]);
            Flight[] ref = in.clone();
            Sorting.mergeSort(ref, new Comparator<Flight>() { public int compare(Flight a, Flight b) { return a.id.compareTo(b.id); } });
            Flight[] rc = Sorting.radixSortById(in), rn = Sorting.radixSortNumericKey(in);
            for (int i = 0; i < ref.length; i++) {
                check(rc[i] == ref[i], "char radix differs at " + i);
                check(rn[i].id.equals(ref[i].id), "numeric radix differs at " + i);
            }
            // variable-length + case collisions in numeric key handled by tie strategy
            Flight[] odd = { fl("b1", "R1", "2026-11-27 01:00", "2026-11-27 01:05", 1), fl("B1", "R1", "2026-11-27 01:00", "2026-11-27 01:05", 1),
                             fl("AB", "R1", "2026-11-27 01:00", "2026-11-27 01:05", 1), fl("A", "R1", "2026-11-27 01:00", "2026-11-27 01:05", 1) };
            Flight[] o1 = Sorting.radixSortNumericKey(odd), o2 = Sorting.radixSortById(odd);
            String x = "", y = "";
            for (int i = 0; i < 4; i++) { x += o1[i].id + " "; y += o2[i].id + " "; }
            check(y.equals("A AB B1 b1 ") && x.equals(y), "numeric=" + x + " char=" + y);
        });

        test("14 maximum subarray: D&C equals O(n^2) reference (random, all-zero, negatives, empty)", () -> {
            Random rng = new Random(42);
            for (int trial = 0; trial < 300; trial++) {
                int n = 1 + rng.nextInt(60);
                long[] a = new long[n];
                for (int i = 0; i < n; i++) a[i] = trial % 2 == 0 ? rng.nextInt(4) : rng.nextInt(21) - 10;
                check(MaxSubarray.divideAndConquer(a).equals(MaxSubarray.bruteForce(a)), "mismatch trial " + trial);
            }
            MaxSubarray.Result z = MaxSubarray.divideAndConquer(new long[288]);
            check(z.sum == 0 && z.low == 0 && z.high == 0 && z.equals(MaxSubarray.bruteForce(new long[288])), "all-zero rule");
            check(MaxSubarray.divideAndConquer(new long[0]).low == -1, "empty");
            AirportSystem s = fresh();
            check(MaxSubarray.divideAndConquer(Analysis.disruptionLoad(s)).sum == 0, "fresh load has no disruption");
            s.runwayClosure("R1", t("2026-11-27 09:00"), t("2026-11-27 11:00"));
            long[] load = Analysis.disruptionLoad(s);
            check(MaxSubarray.divideAndConquer(load).equals(MaxSubarray.bruteForce(load)), "scenario A load matches");
        });

        test("15 Strassen = classical on odd/even sizes and the OD matrix", () -> {
            Random rng = new Random(9);
            int[] sizes = {1, 2, 3, 4, 5, 6, 7, 9, 15, 16, 17, 31, 33};
            for (int n : sizes)
                for (int cut : new int[]{1, 2, 4, 64}) {
                    long[][] A = MatrixOps.random(n, rng, 20), B = MatrixOps.random(n, rng, 20);
                    check(MatrixOps.equal(MatrixOps.classical(A, B), MatrixOps.strassen(A, B, cut)), "n=" + n + " cutoff=" + cut);
                }
            AirportSystem s = fresh();
            List<String> codes = Analysis.airports(s);
            long[][] A = Analysis.odMatrix(s, codes);
            long sum = 0;
            for (long[] row : A) for (long v : row) sum += v;
            check(sum == 1000, "OD matrix counts every flight once");
            for (int i = 1; i < codes.size(); i++) check(codes.get(i - 1).compareTo(codes.get(i)) < 0, "codes sorted");
            check(MatrixOps.equal(MatrixOps.classical(A, A), MatrixOps.strassen(A, A, 1)), "A x A");
        });

        test("16 FKS perfect hashing: all 20 present, absent keys rejected, O(n) space", () -> {
            for (long seed = 1; seed <= 20; seed++) {
                PerfectHash ph = new PerfectHash(PerfectHash.RULE_IDS, seed);
                for (int k : PerfectHash.RULE_IDS) check(ph.contains(k), "missing " + k);
                for (int k = 0; k < 400; k++) {
                    boolean member = false;
                    for (int r : PerfectHash.RULE_IDS) member |= r == k;
                    check(ph.contains(k) == member, "wrong answer for " + k);
                }
                check(ph.totalSecondLevelSlots() <= 80, "sum s^2 <= 4n");
            }
        });

        test("17 registry/BST consistency after a mixed sequence of updates", () -> {
            AirportSystem s = fresh();
            s.cancel("B610505");
            long slot = t("2026-11-27 08:25");
            while (!s.conflicts("R5", slot, slot + 5, "DL10872").isEmpty()) slot += 5;
            s.reschedule("DL10872", slot, -1);
            check(s.find("DL10872").status.equals(Flight.DELAYED), "delayed status");
            check(s.add(fl("NEW1", "R6", "2026-11-27 10:00", "2026-11-27 10:07", 2)) == null, "new runway R6 + 7-min duration");
            s.delete("AC10190");
            check(s.find("AC10190") == null && s.registry().tombstones() >= 1, "tombstone after delete");
            s.massCancel(t("2026-11-27 20:00"), t("2026-11-27 20:30"));
            s.runwayClosure("R6", t("2026-11-27 09:58"), t("2026-11-27 10:02"));
            check(s.find("NEW1").start == t("2026-11-27 10:02") && s.find("NEW1").duration() == 7, "duration preserved");
            check(s.checkConsistency() == null, "consistency: " + s.checkConsistency());
            boolean threw = false;
            try { s.cancel("B610505"); } catch (IllegalArgumentException e) { threw = true; }
            check(threw, "cancel twice");
        });

        test("18 closure blocks later use of the closed window", () -> {
            AirportSystem s = fresh();
            s.runwayClosure("R1", t("2026-11-27 09:00"), t("2026-11-27 11:00"));
            check(s.add(fl("LATE1", "R1", "2026-11-27 09:30", "2026-11-27 09:35", 1)) != null, "closed window refused");
            check(!s.closureConflict("R2", t("2026-11-27 09:30"), t("2026-11-27 09:35")), "closure is per-runway only");
        });

        System.out.println("=== " + passed + " passed, " + failed + " failed ===");
        return failed == 0;
    }
}
