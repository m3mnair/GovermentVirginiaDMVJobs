package obs.db;

import obs.model.JobPosting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JobDatabaseTest {
    @TempDir
    Path temp;

    @Test
    void upsertsByUrlAndSearches() throws Exception {
        try (JobDatabase database = new JobDatabase(temp.resolve("jobs.db"))) {
            JobPosting first = sample("Clerk");
            JobPosting renamed = new JobPosting(first.boardId(), first.boardName(), "Senior Clerk", first.url(),
                    "", "Full-Time", "Richmond", "Dec 1", "Courts", "$1", "$1", "", "", "", "", "", "", 1);
            assertEquals(1, database.upsertAll(List.of(first)));
            assertEquals(1, database.upsertAll(List.of(renamed)));
            assertEquals(1, database.countJobs());
            JobDatabase.JobPage page = database.search("virginia", "senior", 20, 0);
            assertEquals(1, page.total());
            assertEquals("Senior Clerk", page.jobs().get(0).get("title"));
        }
    }

    private static JobPosting sample(String title) {
        return new JobPosting("virginia", "GovermentVirginiaDMVJobs", title,
                "https://www.jobs.virginia.gov/jobs/clerk", "", "Full-Time", "Richmond", "Dec 1",
                "Courts", "$1", "$1", "", "", "", "", "", "", 1);
    }
}
