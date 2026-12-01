package pl.lobbyparkour;

public final class TimeUtil {
    private TimeUtil() {}

    /** 60049 ms -> "60s 49ms" (format z configu: {seconds}, {millis}). */
    public static String time(long ms, String format) {
        if (ms < 0) ms = 0;
        return format.replace("{seconds}", Long.toString(ms / 1000L))
                .replace("{millis}", Long.toString(ms % 1000L));
    }

    /** Czas do resetu: {days}, {hours}, {minutes}. */
    public static String duration(long ms, String format) {
        if (ms < 0) ms = 0;
        long totalMinutes = ms / 60_000L;
        long days = totalMinutes / 1440L;
        long hours = (totalMinutes % 1440L) / 60L;
        long minutes = totalMinutes % 60L;
        return format.replace("{days}", Long.toString(days))
                .replace("{hours}", Long.toString(hours))
                .replace("{minutes}", Long.toString(minutes));
    }
}
