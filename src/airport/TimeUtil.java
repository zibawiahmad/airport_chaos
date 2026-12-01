package airport;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

/**
 * Strict parsing/formatting of "YYYY-MM-DD HH:MM" timestamps.
 * Internally every time is an integer number of minutes since 1970-01-01 00:00 (UTC is used
 * only as a fixed reference; the simulation is "local time" with no DST).
 */
public final class TimeUtil {
    private static final DateTimeFormatter FMT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT);

    private TimeUtil() {}

    /** @throws IllegalArgumentException on a malformed or impossible timestamp. */
    public static long parse(String s) {
        if (s == null) throw new IllegalArgumentException("missing timestamp");
        String t = s.trim();
        if (!t.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")) {
            throw new IllegalArgumentException("malformed timestamp '" + s + "' (expected YYYY-MM-DD HH:MM)");
        }
        try {
            LocalDateTime dt = LocalDateTime.parse(t, FMT);
            return dt.toEpochSecond(ZoneOffset.UTC) / 60;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("invalid timestamp '" + s + "' (" + e.getMessage() + ")");
        }
    }

    public static String format(long epochMinutes) {
        return LocalDateTime.ofEpochSecond(epochMinutes * 60, 0, ZoneOffset.UTC).format(FMT);
    }

    public static String formatHM(long epochMinutes) {
        return format(epochMinutes).substring(11);
    }

    /** Midnight (epoch minutes) of the day containing t. */
    public static long dayStart(long t) {
        return Math.floorDiv(t, 1440) * 1440;
    }
}
