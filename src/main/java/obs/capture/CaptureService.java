package obs.capture;

import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.RunMode;
import obs.time.OvernightWindow;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public final class CaptureService {
    private final JobDatabase database;
    private final LogBook logs;
    private final BoardRunnerFactory runners;
    private final Duration pageDelay;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "obs-capture");
        thread.setDaemon(false);
        return thread;
    });
    private final AtomicReference<RunContext> active = new AtomicReference<>();

    public CaptureService(JobDatabase database, LogBook logs, BoardRunnerFactory runners, Duration pageDelay) {
        this.database = database;
        this.logs = logs;
        this.runners = runners;
        this.pageDelay = pageDelay;
    }

    public boolean running() {
        return active.get() != null;
    }

    public String phase() {
        RunContext context = active.get();
        return context == null ? "Idle" : contextPhase;
    }

    private volatile String contextPhase = "Idle";

    public boolean start(RunMode mode, List<Board> boards, int maxPages, boolean resume) {
        if (boards.isEmpty()) {
            return false;
        }
        RunContext context = new RunContext(mode, maxPages, resume, pageDelay, text -> contextPhase = text);
        if (!active.compareAndSet(null, context)) {
            return false;
        }
        contextPhase = "Opening Chromium";
        rememberStart();
        executor.submit(() -> execute(context, boards));
        return true;
    }

    public void stop() {
        RunContext context = active.get();
        if (context != null) {
            context.requestStop();
            contextPhase = "Stopping";
            logs.info("Stop requested.");
        }
    }

    private void execute(RunContext context, List<Board> boards) {
        String outcome = "OK";
        try {
            logs.info("Run started. Mode " + context.mode().label() + ". "
                    + boards.size() + " board" + (boards.size() == 1 ? "" : "s") + ". "
                    + "Pause between pages: " + context.pageDelay().toSeconds() + " seconds.");
            try (BoardRunner runner = runners.open()) {
                for (Board board : boards) {
                    if (context.shouldStop()) {
                        outcome = context.stoppedByUser() ? "STOPPED" : "WINDOW";
                        logs.warn(outcome.equals("WINDOW")
                                ? "Overnight window closed at 7:00 AM Eastern."
                                : "Run stopped.");
                        break;
                    }
                    try {
                        runner.capture(board, context);
                    } catch (Exception ex) {
                        outcome = "ERROR";
                        logs.error(board.name() + " failed: " + message(ex));
                    }
                    if (context.shouldStop()) {
                        outcome = context.stoppedByUser() ? "STOPPED" : "WINDOW";
                        break;
                    }
                }
            }
            if ("OK".equals(outcome)) {
                logs.info("Run finished.");
            }
        } catch (Exception ex) {
            outcome = "ERROR";
            logs.error("The browser did not stay open: " + message(ex));
        } finally {
            contextPhase = "Idle";
            try {
                database.setSetting("run.lastOutcome", outcome);
                database.setSetting("run.lastFinishedAt", Instant.now().toString());
            } catch (SQLException ignored) {
                // The log already has the outcome.
            }
            active.compareAndSet(context, null);
        }
    }

    private void rememberStart() {
        try {
            database.setSetting("run.lastStartedAt", Instant.now().toString());
            database.setSetting("run.lastOutcome", "RUNNING");
        } catch (SQLException ex) {
            logs.warn("Could not record the run start.");
        }
    }

    private static String message(Exception ex) {
        String text = ex.getMessage();
        if (text == null || text.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    public void shutdown() {
        stop();
        executor.shutdownNow();
    }
}
