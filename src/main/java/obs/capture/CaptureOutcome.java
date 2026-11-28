package obs.capture;

import obs.model.JobPosting;

import java.util.List;

public record CaptureOutcome(boolean complete, boolean ran, List<JobPosting> jobs) {
    public static CaptureOutcome skipped() {
        return new CaptureOutcome(false, false, List.of());
    }

    public static CaptureOutcome partial(List<JobPosting> jobs) {
        return new CaptureOutcome(false, true, jobs);
    }

    public static CaptureOutcome finished(List<JobPosting> jobs) {
        return new CaptureOutcome(true, true, jobs);
    }
}
