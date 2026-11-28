package obs.parse;

import obs.model.JobPosting;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvFilesTest {
    @Test
    void roundTripsQuotes() {
        JobPosting job = new JobPosting("virginia", "GovermentVirginiaDMVJobs", "Clerk, Senior",
                "https://www.jobs.virginia.gov/jobs/1", "", "Full-Time", "Richmond", "", "Agency \"A\"",
                "", "", "", "", "", "", "", "Line one", 2);
        List<JobPosting> parsed = CsvFiles.parse(CsvFiles.toCsv(List.of(job)));
        assertEquals("Clerk, Senior", parsed.get(0).title());
        assertEquals("Agency \"A\"", parsed.get(0).agency());
        assertEquals(2, parsed.get(0).pageNumber());
    }

    @Test
    void rejectsAFileWithoutColumns() {
        assertThrows(IllegalArgumentException.class, () -> CsvFiles.parse("hello\nworld\n"));
    }
}
