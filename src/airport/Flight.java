package airport;

/**
 * One flight record (one CSV row).
 *
 * Times are stored as "epoch minutes" (minutes since 1970-01-01 00:00) so that
 * interval arithmetic is plain integer arithmetic. originalStart/originalEnd never
 * change after loading; start/end are the CURRENT (possibly rescheduled) times.
 */
public class Flight {
    public static final String SCHEDULED = "SCHEDULED";
    public static final String DELAYED = "DELAYED";
    public static final String CANCELLED = "CANCELLED";

    public final String id;
    public final String airline;
    public final String origin;
    public final String destination;
    public final String runway;
    public long start;          // current start (epoch minutes)
    public long end;            // current end   (epoch minutes), interval is [start, end)
    public final long originalStart;
    public final long originalEnd;
    public final int priority;  // 1 = highest
    public String status;

    public Flight(String id, String airline, String origin, String destination, String runway,
                  long start, long end, int priority, String status) {
        this.id = id;
        this.airline = airline;
        this.origin = origin;
        this.destination = destination;
        this.runway = runway;
        this.start = start;
        this.end = end;
        this.originalStart = start;
        this.originalEnd = end;
        this.priority = priority;
        this.status = status;
    }

    /** Duration is always computed from the row, never hard-coded. */
    public long duration() {
        return end - start;
    }

    public boolean isActive() {
        return !CANCELLED.equals(status);
    }

    public long delayMinutes() {
        return start - originalStart;
    }

    @Override
    public String toString() {
        return String.format("%-8s %-3s %s->%s %s [%s, %s) p%d %s", id, airline, origin, destination,
                runway, TimeUtil.format(start), TimeUtil.formatHM(end), priority, status);
    }
}
