package obs.schedule;

import obs.model.RunMode;
import obs.time.OvernightWindow;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class SchedulePlanner {
    public static final Duration AUTOMATIC_GRACE = Duration.ofSeconds(45);
    public static final LocalTime POLL_MORNING = LocalTime.of(11, 59);
    public static final LocalTime POLL_AFTERNOON = LocalTime.of(15, 0);
    public static final String MORNING_SLOT = "11:59 AM";
    public static final String AFTERNOON_SLOT = "3:00 PM";
    private static final DateTimeFormatter POLL_CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US);

    private SchedulePlanner() {
    }

    public static boolean overnightDue(ZonedDateTime now, ZonedDateTime lastStarted, boolean runActive) {
        if (runActive || !OvernightWindow.isOpen(now)) {
            return false;
        }
        if (lastStarted == null) {
            return true;
        }
        return lastStarted.isBefore(OvernightWindow.windowStart(now));
    }

    public static boolean automaticDue(ZonedDateTime now, ZonedDateTime notBefore, ZonedDateTime lastStarted,
                                       int intervalMinutes, boolean runActive) {
        if (runActive || notBefore == null || now.isBefore(notBefore)) {
            return false;
        }
        if (lastStarted == null) {
            return true;
        }
        return !now.isBefore(lastStarted.plusMinutes(intervalMinutes));
    }

    public static ZonedDateTime nextAutomatic(ZonedDateTime now, ZonedDateTime notBefore, ZonedDateTime lastStarted,
                                              int intervalMinutes) {
        ZonedDateTime earliest = notBefore == null ? now.plus(AUTOMATIC_GRACE) : notBefore;
        if (lastStarted != null) {
            ZonedDateTime afterInterval = lastStarted.plusMinutes(intervalMinutes);
            if (afterInterval.isAfter(earliest)) {
                earliest = afterInterval;
            }
        }
        if (earliest.isBefore(now)) {
            return now;
        }
        return earliest;
    }

    public static boolean modeUsesScheduler(RunMode mode) {
        return mode == RunMode.AUTOMATIC || mode == RunMode.OVERNIGHT || mode == RunMode.POLL;
    }

    public static String pollSlot(ZonedDateTime now, ZonedDateTime morningRan, ZonedDateTime afternoonRan, boolean runActive) {
        if (runActive) {
            return null;
        }
        ZonedDateTime local = now.withZoneSameInstant(OvernightWindow.ZONE);
        LocalDate today = local.toLocalDate();
        LocalTime time = local.toLocalTime();
        if (!time.isBefore(POLL_AFTERNOON)) {
            return sameDay(afternoonRan, today) ? null : AFTERNOON_SLOT;
        }
        if (!time.isBefore(POLL_MORNING)) {
            return sameDay(morningRan, today) ? null : MORNING_SLOT;
        }
        return null;
    }

    public static ZonedDateTime nextPoll(ZonedDateTime now, ZonedDateTime morningRan, ZonedDateTime afternoonRan) {
        ZonedDateTime local = now.withZoneSameInstant(OvernightWindow.ZONE);
        LocalDate today = local.toLocalDate();
        ZonedDateTime morning = today.atTime(POLL_MORNING).atZone(OvernightWindow.ZONE);
        ZonedDateTime afternoon = today.atTime(POLL_AFTERNOON).atZone(OvernightWindow.ZONE);
        if (local.isBefore(morning)) {
            return morning;
        }
        if (local.isBefore(afternoon)) {
            return sameDay(morningRan, today) ? afternoon : local;
        }
        return sameDay(afternoonRan, today) ? morning.plusDays(1) : local;
    }

    public static String describePoll(ZonedDateTime now, ZonedDateTime next) {
        ZonedDateTime localNow = now.withZoneSameInstant(OvernightWindow.ZONE);
        ZonedDateTime localNext = next.withZoneSameInstant(OvernightWindow.ZONE);
        if (!localNext.isAfter(localNow)) {
            return "Polling is due now. It compares each board with the listings already saved.";
        }
        String day = localNext.toLocalDate().equals(localNow.toLocalDate()) ? "today" : "tomorrow";
        return "Next poll " + day + " at " + POLL_CLOCK.format(localNext) + " Eastern. It looks for changes against the listings already saved.";
    }

    private static boolean sameDay(ZonedDateTime stamp, LocalDate day) {
        return stamp != null && stamp.withZoneSameInstant(OvernightWindow.ZONE).toLocalDate().equals(day);
    }
}
