package obs.time;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public final class OvernightWindow {
    public static final ZoneId ZONE = ZoneId.of("America/New_York");
    public static final LocalTime START = LocalTime.of(4, 0);
    public static final LocalTime END = LocalTime.of(7, 0);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("h:mm a z");

    private OvernightWindow() {
    }

    public static boolean isOpen(ZonedDateTime now) {
        LocalTime time = now.withZoneSameInstant(ZONE).toLocalTime();
        return !time.isBefore(START) && time.isBefore(END);
    }

    public static ZonedDateTime windowStart(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(ZONE);
        return local.toLocalDate().atTime(START).atZone(ZONE);
    }

    public static ZonedDateTime nextOpen(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(ZONE);
        ZonedDateTime today = local.toLocalDate().atTime(START).atZone(ZONE);
        if (local.toLocalTime().isBefore(START)) {
            return today;
        }
        return today.plusDays(1);
    }

    public static ZonedDateTime nextClose(ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(ZONE);
        return local.toLocalDate().atTime(END).atZone(ZONE);
    }

    public static String describe(ZonedDateTime now) {
        if (isOpen(now)) {
            return "Overnight window is open. It closes at 7:00 AM Eastern.";
        }
        ZonedDateTime open = nextOpen(now);
        ZonedDateTime local = now.withZoneSameInstant(ZONE);
        String day = open.toLocalDate().equals(local.toLocalDate()) ? "today" : "tomorrow";
        return "Overnight window opens " + day + " at 4:00 AM Eastern.";
    }

    public static String clock(ZonedDateTime now) {
        return CLOCK.format(now.withZoneSameInstant(ZONE));
    }

    public static String until(ZonedDateTime from, ZonedDateTime to) {
        Duration duration = Duration.between(from, to);
        if (duration.isNegative()) {
            duration = Duration.ZERO;
        }
        long minutes = duration.toMinutes();
        long hours = minutes / 60;
        long mins = minutes % 60;
        if (hours > 0) {
            return hours + "h " + mins + "m";
        }
        return Math.max(mins, 0) + "m";
    }
}
