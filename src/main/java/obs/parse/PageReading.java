package obs.parse;

import obs.model.JobPosting;

import java.util.List;

public record PageReading(
        List<JobPosting> jobs,
        boolean recognized,
        boolean maintenance,
        boolean nextClickable,
        String nextHref,
        int currentPage,
        String snippet) {

    public String signature() {
        StringBuilder builder = new StringBuilder();
        for (JobPosting job : jobs) {
            builder.append(job.dedupeKey()).append('\n');
        }
        return builder.toString();
    }
}
