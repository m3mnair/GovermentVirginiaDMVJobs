package obs.capture;

import obs.model.JobPosting;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobDiffTest {
    @Test
    void reportsNewUpdatedAndRemovedListings() {
        JobPosting kept = job("Clerk", "https://www.jobs.virginia.gov/jobs/clerk", "Dec 1", "Richmond");
        JobPosting changed = job("Clerk", "https://www.jobs.virginia.gov/jobs/clerk", "Dec 9", "Richmond");
        JobPosting gone = job("Analyst", "https://www.jobs.virginia.gov/jobs/analyst", "Dec 2", "Norfolk");
        JobPosting created = job("Nurse", "https://www.jobs.virginia.gov/jobs/nurse", "Dec 3", "Roanoke");

        List<JobDiff.Change> changes = JobDiff.compare(List.of(kept, gone), List.of(changed, created), true);
        assertEquals("1 new, 1 updated, 1 removed", JobDiff.summary(changes));
        assertTrue(changes.stream().anyMatch(change -> change.type().equals("NEW") && change.title().equals("Nurse")));
        assertTrue(changes.stream().anyMatch(change -> change.type().equals("UPDATED") && change.detail().contains("Closing date")));
        assertTrue(changes.stream().anyMatch(change -> change.type().equals("REMOVED") && change.title().equals("Analyst")));
    }

    @Test
    void ignoresBlankFieldsAndKeepsUnvisitedListings() {
        JobPosting saved = job("Clerk", "https://www.jobs.virginia.gov/jobs/clerk", "Dec 1", "Richmond");
        JobPosting fetched = new JobPosting(saved.boardId(), saved.boardName(), saved.title(), saved.url(),
                "", "", saved.location(), saved.closingDate(), saved.agency(), "", "", "", "", "", "", "", "", 4);
        List<JobDiff.Change> partial = JobDiff.compare(List.of(saved), List.of(fetched), false);
        assertEquals("no changes against the saved listings", JobDiff.summary(partial));
        JobPosting other = job("Analyst", "https://www.jobs.virginia.gov/jobs/analyst", "Dec 2", "Norfolk");
        List<JobDiff.Change> stopped = JobDiff.compare(List.of(saved, other), List.of(fetched), false);
        assertTrue(stopped.stream().noneMatch(change -> change.type().equals("REMOVED")));
    }

    private static JobPosting job(String title, String url, String closing, String location) {
        return new JobPosting("virginia", "GovermentVirginiaDMVJobs", title, url, "", "Full-Time", location, closing,
                "Courts", "", "", "", "", "", "", "", "", 1);
    }
}
