package obs.schedule;

import obs.Preferences;
import obs.capture.CaptureService;
import obs.log.LogBook;
import obs.model.RunMode;
import obs.time.OvernightWindow;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class RunScheduler {
    private final Preferences preferences;
    private final CaptureService capture;
    private final LogBook logs;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "obs-schedule");
        thread.setDaemon(true);
        return thread;
    });

    public RunScheduler(Preferences preferences, CaptureService capture, LogBook logs) {
        this.preferences = preferences;
        this.capture = capture;
        this.logs = logs;
    }

    public void start() {
        executor.scheduleWithFixedDelay(this::tick, 5, 15, TimeUnit.SECONDS);
    }

    public void armAutomatic() {
        preferences.instant("schedule.notBefore", Instant.now().plus(SchedulePlanner.AUTOMATIC_GRACE));
    }

    public void disarmAutomatic() {
        preferences.clear("schedule.notBefore");
    }

    void tick() {
        try {
            RunMode mode = preferences.mode();
            ZonedDateTime now = ZonedDateTime.now(OvernightWindow.ZONE);
            Instant last = preferences.instant("run.lastStartedAt").orElse(null);
            ZonedDateTime lastStarted = last == null ? null : Preferences.atEastern(last);
            boolean active = capture.running();
            if (mode == RunMode.OVERNIGHT && SchedulePlanner.overnightDue(now, lastStarted, active)) {
                logs.info("Overnight window is open. Starting the 4:00 AM run.");
                capture.start(RunMode.OVERNIGHT, preferences.boards(), 0, true);
                return;
            }
            if (mode == RunMode.POLL) {
                ZonedDateTime morning = preferences.instant("poll.morningAt").map(Preferences::atEastern).orElse(null);
                ZonedDateTime afternoon = preferences.instant("poll.afternoonAt").map(Preferences::atEastern).orElse(null);
                String slot = SchedulePlanner.pollSlot(now, morning, afternoon, active);
                if (slot != null && capture.start(RunMode.POLL, preferences.boards(), 0, false, slot)) {
                    logs.info("Polling " + slot + " Eastern. Comparing listings already saved.");
                    String key = SchedulePlanner.MORNING_SLOT.equals(slot) ? "poll.morningAt" : "poll.afternoonAt";
                    preferences.instant(key, Instant.now());
                }
                return;
            }
            if (mode == RunMode.AUTOMATIC) {
                Instant notBeforeInstant = preferences.instant("schedule.notBefore").orElse(null);
                ZonedDateTime notBefore = notBeforeInstant == null ? null : Preferences.atEastern(notBeforeInstant);
                if (SchedulePlanner.automaticDue(now, notBefore, lastStarted, preferences.intervalMinutes(), active)) {
                    logs.info("Automatic run is due.");
                    capture.start(RunMode.AUTOMATIC, preferences.boards(), 0, true);
                }
            }
        } catch (RuntimeException ex) {
            logs.error("Scheduler tick failed: " + ex.getMessage());
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
