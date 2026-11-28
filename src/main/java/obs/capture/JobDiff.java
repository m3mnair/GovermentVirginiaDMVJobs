package obs.capture;

import obs.model.JobPosting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class JobDiff {
    private JobDiff() {
    }

    public record Change(String boardId, String boardName, String type, String dedupeKey, String title, String url, String detail) {
    }

    public static List<Change> compare(List<JobPosting> previous, List<JobPosting> fetched, boolean complete) {
        Map<String, JobPosting> saved = new LinkedHashMap<>();
        for (JobPosting job : previous) {
            saved.put(job.dedupeKey(), job);
        }
        Map<String, JobPosting> seen = new LinkedHashMap<>();
        for (JobPosting job : fetched) {
            seen.put(job.dedupeKey(), job);
        }
        List<Change> changes = new ArrayList<>();
        for (JobPosting job : seen.values()) {
            JobPosting prior = saved.get(job.dedupeKey());
            if (prior == null) {
                changes.add(change(job, "NEW", "New listing"));
                continue;
            }
            String detail = fields(prior, job);
            if (!detail.isEmpty()) {
                changes.add(change(job, "UPDATED", detail));
            }
        }
        if (complete) {
            for (JobPosting prior : saved.values()) {
                if (!seen.containsKey(prior.dedupeKey())) {
                    changes.add(change(prior, "REMOVED", "No longer on the board"));
                }
            }
        }
        return changes;
    }

    public static String summary(List<Change> changes) {
        int created = count(changes, "NEW");
        int updated = count(changes, "UPDATED");
        int removed = count(changes, "REMOVED");
        if (created == 0 && updated == 0 && removed == 0) {
            return "no changes against the saved listings";
        }
        return created + " new, " + updated + " updated, " + removed + " removed";
    }

    private static int count(List<Change> changes, String type) {
        int count = 0;
        for (Change change : changes) {
            if (type.equals(change.type())) {
                count++;
            }
        }
        return count;
    }

    private static Change change(JobPosting job, String type, String detail) {
        return new Change(job.boardId(), job.boardName(), type, job.dedupeKey(), job.title(), job.url(), detail);
    }

    private static String fields(JobPosting prior, JobPosting next) {
        List<String> parts = new ArrayList<>();
        differ(parts, "Title", prior.title(), next.title());
        differ(parts, "URL", prior.url(), next.url());
        differ(parts, "Category", prior.category(), next.category());
        differ(parts, "Employment", prior.employmentType(), next.employmentType());
        differ(parts, "Location", prior.location(), next.location());
        differ(parts, "Closing date", prior.closingDate(), next.closingDate());
        differ(parts, "Agency", prior.agency(), next.agency());
        differ(parts, "Hiring range", prior.hiringRange(), next.hiringRange());
        differ(parts, "Salary", prior.salary(), next.salary());
        differ(parts, "Job number", prior.jobNumber(), next.jobNumber());
        differ(parts, "Opened", prior.dateOpened(), next.dateOpened());
        differ(parts, "Department", prior.department(), next.department());
        differ(parts, "Grade", prior.grade(), next.grade());
        differ(parts, "Openings", prior.openings(), next.openings());
        differ(parts, "Summary", prior.summary(), next.summary());
        String joined = String.join("; ", parts);
        return joined.length() > 500 ? joined.substring(0, 500) : joined;
    }

    private static void differ(List<String> parts, String label, String before, String after) {
        String next = after == null ? "" : after.trim();
        String prior = before == null ? "" : before.trim();
        if (next.isEmpty() || next.equals(prior)) {
            return;
        }
        parts.add(label + ": " + prior + " → " + next);
    }
}
