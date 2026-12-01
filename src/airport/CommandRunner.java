package airport;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Command interpreter shared by the interactive menu and batch mode.
 * Timestamps may be quoted ("2026-11-27 09:00") or written as two tokens (2026-11-27 09:00).
 */
public class CommandRunner {
    private final AirportSystem sys;

    public CommandRunner(AirportSystem sys) {
        this.sys = sys;
    }

    // ------------------------------------------------------------------ tokenizer
    static List<String> tokenize(String line) {
        List<String> raw = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false, has = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') { inQ = !inQ; has = true; continue; }
            if (!inQ && Character.isWhitespace(c)) {
                if (has || cur.length() > 0) { raw.add(cur.toString()); cur.setLength(0); has = false; }
            } else { cur.append(c); }
        }
        if (inQ) throw new IllegalArgumentException("unterminated quote");
        if (has || cur.length() > 0) raw.add(cur.toString());
        // merge an unquoted "YYYY-MM-DD" "HH:MM" pair into one timestamp token
        List<String> out = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String t = raw.get(i);
            if (t.matches("\\d{4}-\\d{2}-\\d{2}") && i + 1 < raw.size() && raw.get(i + 1).matches("\\d{1,2}:\\d{2}")) {
                out.add(t + " " + raw.get(++i));
            } else out.add(t);
        }
        return out;
    }

    private static void need(List<String> a, int n, String usage) {
        if (a.size() < n) throw new IllegalArgumentException("usage: " + usage);
    }

    private void requireLoaded() {
        if (sys.loadedFile == null && sys.allFlights().isEmpty())
            throw new IllegalArgumentException("no data loaded - run LOAD <file> first");
    }

    // ------------------------------------------------------------------ dispatcher
    /** @return false when the user asked to exit. */
    public boolean execute(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return true;
        List<String> a;
        try {
            a = tokenize(trimmed);
        } catch (IllegalArgumentException e) {
            System.out.println("ERROR: " + e.getMessage());
            return true;
        }
        String cmd = a.get(0).toUpperCase();
        try {
            switch (cmd) {
                case "EXIT": case "QUIT": return false;
                case "HELP": System.out.println(help()); break;
                case "LOAD": cmdLoad(a); break;
                case "STATS": System.out.print(sys.stats()); break;
                case "LIST_RUNWAY": requireLoaded(); cmdList(a); break;
                case "FIND": requireLoaded(); cmdFind(a); break;
                case "ADD": requireLoaded(); cmdAdd(a); break;
                case "CANCEL": requireLoaded(); cmdCancel(a); break;
                case "DELETE": requireLoaded(); cmdDelete(a); break;
                case "RESCHEDULE": requireLoaded(); cmdReschedule(a); break;
                case "CHECK_CONFLICT": requireLoaded(); cmdCheck(a); break;
                case "PREDSUCC": requireLoaded(); cmdPredSucc(a); break;
                case "RUNWAY_CLOSURE": requireLoaded(); cmdClosure(a); break;
                case "EMERGENCY_INSERT": requireLoaded(); cmdEmergency(a); break;
                case "MASS_CANCEL": requireLoaded(); cmdMassCancel(a); break;
                case "SORT_PRIORITY": requireLoaded(); cmdSortPriority(a); break;
                case "SORT_ID": requireLoaded(); cmdSortId(a); break;
                case "STABILITY_DEMO": requireLoaded(); System.out.print(stabilityDemo(sys.allFlights())); break;
                case "ANALYZE": requireLoaded(); System.out.print(Analysis.analyze(sys)); break;
                case "MATRIX": requireLoaded(); System.out.print(Analysis.matrix(sys, a.size() > 1 ? Integer.parseInt(a.get(1)) : 2)); break;
                case "PERFECT_HASH": cmdPerfect(a); break;
                case "BENCHMARK": Benchmark.runAll(a.size() > 1 ? a.get(1) : "ALL"); break;
                case "TRACE": cmdTrace(a); break;
                case "CHECK_CONSISTENCY": {
                    String r = sys.checkConsistency();
                    System.out.println(r == null ? "Registry/BST consistency: OK" : "INCONSISTENT: " + r);
                    break;
                }
                case "RUN": need(a, 2, "RUN <command-file>"); runFile(a.get(1)); break;
                default: System.out.println("ERROR: unknown command '" + a.get(0) + "' (type HELP)");
            }
        } catch (IllegalArgumentException e) {
            System.out.println("ERROR: " + e.getMessage());
        } catch (IOException e) {
            System.out.println("ERROR: I/O - " + e.getMessage());
        }
        return true;
    }

    // ------------------------------------------------------------------ commands
    private void cmdLoad(List<String> a) throws IOException {
        need(a, 2, "LOAD <csv-file>");
        AirportSystem.LoadReport r = sys.load(a.get(1));
        System.out.print(r.format());
    }

    private void cmdList(List<String> a) {
        need(a, 2, "LIST_RUNWAY <runway> [\"from\" \"to\"]");
        RunwayBST t = sys.runway(a.get(1));
        if (t == null) throw new IllegalArgumentException("unknown runway " + a.get(1));
        List<Flight> list = a.size() >= 4 ? t.rangeByStart(TimeUtil.parse(a.get(2)), TimeUtil.parse(a.get(3))) : t.inorder();
        System.out.println("Runway " + t.runway + (a.size() >= 4 ? " starts in [" + a.get(2) + ", " + a.get(3) + ")" : " (inorder)")
                + ": " + list.size() + " active flight(s)");
        for (Flight f : list) System.out.println("  " + f);
    }

    private void cmdFind(List<String> a) {
        need(a, 2, "FIND <flight_id>");
        Flight f = sys.find(a.get(1));
        int probes = sys.registry().lastProbes;
        if (f == null) System.out.println("NOT FOUND: " + a.get(1) + " (" + probes + " probe(s))");
        else {
            System.out.println("FOUND (" + probes + " probe(s)): " + f);
            if (f.start != f.originalStart)
                System.out.println("  original slot [" + TimeUtil.format(f.originalStart) + ", " + TimeUtil.formatHM(f.originalEnd) + "), delay " + f.delayMinutes() + " min");
        }
    }

    private Flight flightFromArgs(List<String> a, String usage) {
        need(a, 9, usage);
        return AirportSystem.makeFlight(a.get(1), a.get(2), a.get(3), a.get(4), a.get(5), a.get(6), a.get(7), a.get(8), Flight.SCHEDULED);
    }

    private static final String ADD_USAGE = "ADD <id> <airline> <origin> <dest> <runway> \"<start>\" \"<end>\" <priority>";

    private void cmdAdd(List<String> a) {
        Flight f = flightFromArgs(a, ADD_USAGE);
        String err = sys.add(f);
        if (err != null) throw new IllegalArgumentException(err);
        System.out.println("ADDED " + f);
    }

    private void cmdCancel(List<String> a) {
        need(a, 2, "CANCEL <flight_id>");
        AirportSystem.Change c = sys.cancel(a.get(1));
        System.out.println("CANCELLED " + c.flight.id + " (was " + c.oldStatus + " [" + TimeUtil.format(c.oldStart) + ", "
                + TimeUtil.formatHM(c.oldEnd) + ")); removed from BST " + c.flight.runway + ", kept in registry");
    }

    private void cmdDelete(List<String> a) {
        need(a, 2, "DELETE <flight_id>");
        Flight f = sys.delete(a.get(1));
        System.out.println("DELETED " + f.id + " from registry (tombstone) and BST");
    }

    private void cmdReschedule(List<String> a) {
        need(a, 3, "RESCHEDULE <flight_id> \"<new start>\" [\"<new end>\"]");
        long s = TimeUtil.parse(a.get(2));
        long e = a.size() > 3 ? TimeUtil.parse(a.get(3)) : -1;
        AirportSystem.Change c = sys.reschedule(a.get(1), s, e);
        System.out.println("RESCHEDULED " + c.flight.id + ": [" + TimeUtil.format(c.oldStart) + ", " + TimeUtil.formatHM(c.oldEnd)
                + ") " + c.oldStatus + " -> [" + TimeUtil.format(c.newStart) + ", " + TimeUtil.formatHM(c.newEnd) + ") " + c.newStatus);
    }

    private void cmdCheck(List<String> a) {
        need(a, 4, "CHECK_CONFLICT <runway> \"<start>\" \"<end>\"");
        long s = TimeUtil.parse(a.get(2)), e = TimeUtil.parse(a.get(3));
        if (s >= e) throw new IllegalArgumentException("start must be before end");
        List<Flight> c = sys.conflicts(a.get(1), s, e, null);
        boolean cl = sys.closureConflict(a.get(1), s, e);
        if (c.isEmpty() && !cl) System.out.println("NO CONFLICT on " + a.get(1) + " for [" + a.get(2) + ", " + a.get(3) + ")");
        else {
            System.out.println("CONFLICT on " + a.get(1) + " for [" + a.get(2) + ", " + a.get(3) + "): " + AirportSystem.ids(c)
                    + (cl ? " + runway closure" : ""));
            for (Flight f : c) System.out.println("  " + f);
        }
    }

    private void cmdPredSucc(List<String> a) {
        need(a, 3, "PREDSUCC <runway> \"<time>\"");
        RunwayBST t = sys.runway(a.get(1));
        if (t == null) throw new IllegalArgumentException("unknown runway " + a.get(1));
        long s = TimeUtil.parse(a.get(2));
        RunwayBST.Node p = t.predecessor(s, ""), q = t.successor(s, "");
        System.out.println("Predecessor of " + a.get(2) + " on " + t.runway + ": " + (p == null ? "none" : p.flight));
        System.out.println("Successor   of " + a.get(2) + " on " + t.runway + ": " + (q == null ? "none" : q.flight));
    }

    private void cmdClosure(List<String> a) {
        need(a, 4, "RUNWAY_CLOSURE <runway> \"<start>\" \"<end>\"");
        AirportSystem.CrisisReport r = sys.runwayClosure(a.get(1), TimeUtil.parse(a.get(2)), TimeUtil.parse(a.get(3)));
        System.out.print(r.format());
        String c = sys.checkConsistency();
        System.out.println("  Registry/BST consistency after closure: " + (c == null ? "OK" : "BROKEN - " + c));
    }

    private void cmdEmergency(List<String> a) {
        Flight req = flightFromArgs(a, "EMERGENCY_INSERT <id> <airline> <origin> <dest> <runway> \"<start>\" \"<end>\" <priority> [ACCEPT]");
        boolean accept = a.size() > 9 && a.get(9).equalsIgnoreCase("ACCEPT");
        if (a.size() <= 9 && interactive) {
            // first just check, then ask the operator
            AirportSystem.EmergencyResult probe = sys.emergencyInsert(req, false);
            printEmergency(req, probe);
            if (!probe.inserted && probe.offeredStart >= 0 && probe.error == null) {
                System.out.print("Insert " + req.id + " at the offered slot " + TimeUtil.format(probe.offeredStart) + "? (y/n): ");
                String ans = in.hasNextLine() ? in.nextLine().trim() : "n";
                if (ans.equalsIgnoreCase("y") || ans.equalsIgnoreCase("yes")) printEmergency(req, sys.emergencyInsert(req, true));
                else System.out.println("Not inserted (operator declined). Existing flights untouched.");
            }
            return;
        }
        printEmergency(req, sys.emergencyInsert(req, accept));
    }

    private void printEmergency(Flight req, AirportSystem.EmergencyResult r) {
        System.out.println("=== EMERGENCY_INSERT " + req.id + " on " + req.runway + " requested [" + TimeUtil.format(r.requestedStart)
                + ", " + TimeUtil.formatHM(r.requestedEnd) + ") priority " + req.priority + " ===");
        if (r.error != null) { System.out.println("  ERROR: " + r.error); return; }
        if (r.conflicts.isEmpty() && !r.closureConflict) {
            System.out.println("  Requested interval is CONFLICT-FREE.");
        } else {
            System.out.println("  CONFLICT: requested interval overlaps " + AirportSystem.ids(r.conflicts) + (r.closureConflict ? " + runway closure" : ""));
            for (Flight f : r.conflicts) System.out.println("    " + f);
            if (r.offeredStart >= 0)
                System.out.println("  Earliest feasible later slot (5-min steps, existing flights NOT moved): ["
                        + TimeUtil.format(r.offeredStart) + ", " + TimeUtil.formatHM(r.offeredEnd) + ")  (+"
                        + (r.offeredStart - r.requestedStart) + " min)");
            else System.out.println("  No feasible slot found in the search horizon.");
        }
        if (r.inserted) System.out.println("  INSERTED: " + r.flight);
        else if (!(r.conflicts.isEmpty() && !r.closureConflict))
            System.out.println("  NOT inserted (add ACCEPT to the command to insert at the offered slot).");
        String c = sys.checkConsistency();
        System.out.println("  Registry/BST consistency: " + (c == null ? "OK" : "BROKEN - " + c));
    }

    private void cmdMassCancel(List<String> a) {
        need(a, 3, "MASS_CANCEL \"<start>\" \"<end>\"");
        AirportSystem.CrisisReport r = sys.massCancel(TimeUtil.parse(a.get(1)), TimeUtil.parse(a.get(2)));
        System.out.print(r.format());
        String c = sys.checkConsistency();
        System.out.println("  Registry/BST consistency after mass cancel: " + (c == null ? "OK" : "BROKEN - " + c));
    }

    private void cmdSortPriority(List<String> a) {
        int show = a.size() > 1 ? Integer.parseInt(a.get(1)) : 15;
        List<Flight> in = sys.allFlights();
        Flight[] out = Sorting.countingSortByPriority(in);
        System.out.println("=== SORT_PRIORITY (stable counting sort, all " + out.length + " registry flights in load order) ===");
        int[] cnt = new int[4];
        for (Flight f : out) if (f.priority >= 1 && f.priority <= 3) cnt[f.priority]++;
        System.out.println("  counts: p1=" + cnt[1] + " p2=" + cnt[2] + " p3=" + cnt[3]);
        for (int i = 0; i < Math.min(show, out.length); i++)
            System.out.printf("  %4d. %s (input position %d)%n", i + 1, out[i], indexOf(in, out[i]));
        System.out.println("  stability check (equal priorities keep input order): " + (isStableByPriority(in, out) ? "STABLE" : "NOT STABLE"));
    }

    private void cmdSortId(List<String> a) {
        boolean numeric = a.size() > 1 && a.get(1).equalsIgnoreCase("NUMERIC");
        int show = 15;
        for (int i = 1; i < a.size(); i++) if (a.get(i).matches("\\d+")) show = Integer.parseInt(a.get(i));
        Flight[] in = sys.allFlights().toArray(new Flight[0]);
        Flight[] out = numeric ? Sorting.radixSortNumericKey(in) : Sorting.radixSortById(in);
        System.out.println("=== SORT_ID (" + (numeric ? "LSD radix on numeric key = base-37 of first 12 chars, ties re-sorted by characters"
                : "character-based LSD radix sort: exact lexicographic order") + ") ===");
        for (int i = 0; i < Math.min(show, out.length); i++)
            System.out.printf("  %4d. %s%s%n", i + 1, out[i].id, numeric ? "  key=" + Sorting.numericKey(out[i].id) : "");
        boolean ok = true;
        for (int i = 1; i < out.length; i++) if (out[i - 1].id.compareTo(out[i].id) > 0) ok = false;
        System.out.println("  verified non-decreasing by String.compareTo: " + (ok ? "YES" : "NO"));
    }

    private void cmdPerfect(List<String> a) {
        int[] q = new int[a.size() - 1];
        for (int i = 1; i < a.size(); i++) q[i - 1] = Integer.parseInt(a.get(i));
        System.out.print(Analysis.perfectHash(q));
    }

    private void cmdTrace(List<String> a) {
        need(a, 2, "TRACE ON|OFF");
        Trace.on = a.get(1).equalsIgnoreCase("ON");
        System.out.println("TRACE " + (Trace.on ? "ON" : "OFF"));
    }

    // ------------------------------------------------------------------ helpers
    static int indexOf(List<Flight> list, Flight f) {
        for (int i = 0; i < list.size(); i++) if (list.get(i) == f) return i;
        return -1;
    }

    static boolean isStableByPriority(List<Flight> in, Flight[] out) {
        for (int i = 1; i < out.length; i++) {
            if (out[i - 1].priority > out[i].priority) return false;
            if (out[i - 1].priority == out[i].priority && indexOf(in, out[i - 1]) > indexOf(in, out[i])) return false;
        }
        return true;
    }

    static String stabilityDemo(List<Flight> all) {
        List<Flight> sample = new ArrayList<>(all.subList(0, Math.min(10, all.size())));
        Flight[] out = Sorting.countingSortByPriority(sample);
        StringBuilder sb = new StringBuilder("=== STABILITY DEMO: counting sort by priority on the first " + sample.size() + " flights ===\n");
        sb.append("  input : ");
        for (int i = 0; i < sample.size(); i++) sb.append(sample.get(i).id).append("(p").append(sample.get(i).priority).append(",#").append(i).append(") ");
        sb.append("\n  output: ");
        for (Flight f : out) sb.append(f.id).append("(p").append(f.priority).append(",#").append(indexOf(sample, f)).append(") ");
        sb.append("\n  Within each priority the input positions (#) stay increasing => the sort is STABLE: ")
          .append(isStableByPriority(sample, out) ? "verified" : "FAILED").append('\n');
        return sb.toString();
    }

    public void runFile(String path) throws IOException {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                if (line.trim().startsWith("#")) { System.out.println(line); continue; }
                System.out.println("\n> " + line.trim());
                if (!execute(line)) break;
            }
        }
    }

    // ------------------------------------------------------------------ interactive menu
    private boolean interactive = false;
    private Scanner in;

    private static final String[][] MENU = {
            {"LOAD", "csv file"}, {"STATS", ""}, {"LIST_RUNWAY", "runway"}, {"FIND", "flight_id"},
            {"ADD", "id airline origin dest runway \"start\" \"end\" priority"}, {"CANCEL", "flight_id"},
            {"RESCHEDULE", "flight_id \"new start\""}, {"CHECK_CONFLICT", "runway \"start\" \"end\""},
            {"RUNWAY_CLOSURE", "runway \"start\" \"end\""},
            {"EMERGENCY_INSERT", "id airline origin dest runway \"start\" \"end\" priority"},
            {"MASS_CANCEL", "\"start\" \"end\""}, {"SORT_PRIORITY", "[how many to show]"}, {"SORT_ID", "[NUMERIC] [how many]"},
            {"ANALYZE", ""}, {"MATRIX", "[strassen cutoff]"}, {"PERFECT_HASH", "[keys to look up]"},
            {"BENCHMARK", "[ALL|HASH|BST|SORT|MATRIX]"}, {"TRACE", "ON|OFF"}, {"CHECK_CONSISTENCY", ""},
            {"STABILITY_DEMO", ""}, {"RUN", "command file"}, {"HELP", ""}, {"EXIT", ""}};

    public void interactiveLoop() {
        interactive = true;
        in = new Scanner(System.in);
        System.out.println("AIRPORT CHAOS - Flight Scheduling & Crisis Recovery Engine (CP3)");
        while (true) {
            System.out.println("\n---------------- MENU ----------------");
            for (int i = 0; i < MENU.length; i++) System.out.printf("%2d) %-17s %s%n", i + 1, MENU[i][0], MENU[i][1]);
            System.out.print("Choose a number, or type a full command: ");
            if (!in.hasNextLine()) break;
            String choice = in.nextLine().trim();
            if (choice.isEmpty()) continue;
            String line = choice;
            if (choice.matches("\\d+")) {
                int k = Integer.parseInt(choice) - 1;
                if (k < 0 || k >= MENU.length) { System.out.println("ERROR: no such menu item"); continue; }
                line = MENU[k][0];
                if (!MENU[k][1].isEmpty()) {
                    System.out.print("  arguments (" + MENU[k][1] + "): ");
                    line += " " + (in.hasNextLine() ? in.nextLine().trim() : "");
                }
            }
            if (!execute(line)) break;
        }
        System.out.println("Bye.");
    }

    public static String help() {
        return String.join("\n",
                "Commands (timestamps: \"YYYY-MM-DD HH:MM\", quotes optional):",
                "  LOAD <csv>                                   reset everything and load a CSV",
                "  STATS                                        counts, BST heights, hash probes/load factor, consistency",
                "  LIST_RUNWAY <R> [\"from\" \"to\"]               inorder listing / time-range search on a runway BST",
                "  FIND <id>                                    hash lookup (shows probe count)",
                "  ADD <id> <airline> <orig> <dest> <R> \"start\" \"end\" <prio>",
                "  CANCEL <id>                                  mark CANCELLED, remove from BST, keep in registry",
                "  DELETE <id>                                  hard delete (tombstone demo)",
                "  RESCHEDULE <id> \"new start\" [\"new end\"]       duration preserved if end omitted",
                "  CHECK_CONFLICT <R> \"start\" \"end\"",
                "  PREDSUCC <R> \"time\"                          BST predecessor/successor of a time",
                "  RUNWAY_CLOSURE <R> \"start\" \"end\"             scenario A",
                "  EMERGENCY_INSERT <id> <airline> <orig> <dest> <R> \"start\" \"end\" <prio> [ACCEPT]   scenario B",
                "  MASS_CANCEL \"start\" \"end\"                    scenario C",
                "  SORT_PRIORITY [n]      SORT_ID [NUMERIC] [n]      STABILITY_DEMO",
                "  ANALYZE                                      max-subarray disruption window (D&C + O(n^2) check)",
                "  MATRIX [cutoff]                              OD flight-count matrix, A x A classical vs Strassen",
                "  PERFECT_HASH [k ...]                         FKS perfect hashing of the 20 rule IDs",
                "  BENCHMARK [ALL|HASH|BST|SORT|MATRIX]",
                "  TRACE ON|OFF   CHECK_CONSISTENCY   RUN <file>   HELP   EXIT");
    }
}
