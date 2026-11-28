package obs.capture;

import obs.model.RunMode;
import obs.time.OvernightWindow;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class RunContext {
    private final AtomicBoolean stop = new AtomicBoolean();
    private final RunMode mode;
    private final int maxPages;
    private final boolean resume;
    private final Duration pageDelay;
    private final Consumer<String> phase;
    private final String slot;

    public RunContext(RunMode mode, int maxPages, boolean resume, Duration pageDelay, Consumer<String> phase) {
        this(mode, maxPages, resume, pageDelay, phase, mode.label());
    }

    public RunContext(RunMode mode, int maxPages, boolean resume, Duration pageDelay, Consumer<String> phase, String slot) {
        this.mode = mode;
        this.maxPages = maxPages;
        this.resume = resume;
        this.pageDelay = pageDelay;
        this.phase = phase == null ? text -> { } : phase;
        this.slot = slot == null || slot.isBlank() ? mode.label() : slot;
    }

    public String slot() {
        return slot;
    }

    public RunMode mode() {
        return mode;
    }

    public int maxPages() {
        return maxPages;
    }

    public boolean resume() {
        return resume;
    }

    public Duration pageDelay() {
        return pageDelay;
    }

    public void phase(String text) {
        phase.accept(text);
    }

    public void requestStop() {
        stop.set(true);
    }

    public boolean stoppedByUser() {
        return stop.get();
    }

    public boolean shouldStop() {
        if (stop.get()) {
            return true;
        }
        return mode == RunMode.OVERNIGHT && !OvernightWindow.isOpen(ZonedDateTime.now(OvernightWindow.ZONE));
    }
}
