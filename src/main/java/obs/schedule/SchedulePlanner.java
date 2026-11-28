package obs.schedule;

import obs.model.RunMode;
import obs.time.OvernightWindow;

import java.time.Duration;
import java.time.ZonedDateTime;

public final class SchedulePlanner {
    public static final Duration AUTOMATIC_GRACE = Duration.ofSeconds(45);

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
        return mode == RunMode.AUTOMATIC || mode == RunMode.OVERNIGHT;
    }
}
