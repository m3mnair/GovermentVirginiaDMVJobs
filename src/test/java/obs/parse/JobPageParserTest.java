package obs.parse;

import obs.model.Board;
import obs.model.JobPosting;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobPageParserTest {
    @Test
    void readsVirginiaColumnsAndTheNextLink() {
        PageReading reading = JobPageParser.read(Board.VIRGINIA, 1, page(false), Board.VIRGINIA.startUrl());
        assertTrue(reading.recognized());
        assertTrue(reading.nextClickable());
        assertEquals(2, reading.jobs().size());
        JobPosting first = reading.jobs().get(0);
        assertEquals("Senior Tech Squad Support Technician", first.title());
        assertEquals("https://www.jobs.virginia.gov/jobs/example-one", first.url());
        assertEquals("Wage (Hourly)", first.employmentType());
        assertEquals("VCU Main Campus", first.location());
        assertEquals("Virginia Commonwealth University", first.agency());
        assertEquals("$20.00 hourly", first.hiringRange());
    }

    @Test
    void stopsWhenNextIsDisabled() {
        PageReading reading = JobPageParser.read(Board.VIRGINIA, 2, page(true), Board.VIRGINIA.startUrl());
        assertFalse(reading.nextClickable());
        assertEquals(1, reading.jobs().size());
    }

    @Test
    void flagsAMaintenancePageWithoutListings() {
        String html = "<html><head><title>We'll be back</title></head><body><h1>Down for maintenance</h1></body></html>";
        PageReading reading = JobPageParser.read(Board.VIRGINIA, 1, html, Board.VIRGINIA.startUrl());
        assertTrue(reading.maintenance());
        assertTrue(reading.snippet().toLowerCase().contains("maintenance"));
    }

    @Test
    void doesNotTreatAMaintenanceJobTitleAsTheWholeSite() {
        String html = """
                <table><thead><tr><th>Title</th><th>Location</th><th>Agency</th></tr></thead>
                <tbody><tr><td><a href="https://www.governmentjobs.com/jobs/42/helper">Sewer Maintenance Helper</a></td>
                <td>Maui</td><td>County</td></tr></tbody></table>
                """;
        PageReading reading = JobPageParser.read(Board.GOVERNMENT, 1, html, Board.GOVERNMENT.startUrl());
        assertFalse(reading.maintenance());
        assertEquals("Sewer Maintenance Helper", reading.jobs().get(0).title());
    }

    @Test
    void readsExpandedDcText() {
        String block = """
                Data Scientist
                Job ID: 24879
                Location: 2000 14th Street NE
                Department: OIT - Innovation & Performance
                Posted Date: 11/03/2026
                Close Date: 12/05/2026
                Minimum Salary: $86,794.00
                Maximum Salary: $110,203.00
                Grade: 12
                Available Openings: 1
                Job Summary: The Data Scientist position will work on transportation data.
                """;
        List<JobPosting> jobs = JobPageParser.fromPlainBlocks(Board.DC, 1, List.of(block));
        assertEquals(1, jobs.size());
        assertEquals("Data Scientist", jobs.get(0).title());
        assertEquals("24879", jobs.get(0).jobNumber());
        assertEquals("2000 14th Street NE", jobs.get(0).location());
        assertTrue(jobs.get(0).hiringRange().contains("86,794"));
    }

    @Test
    void readsGovernmentJobCards() {
        String html = """
                <html><body>
                <a href="https://www.governmentjobs.com/jobs/111/sewer-helper">Sewer Maintenance Helper (BC-05)</a>
                </body></html>
                """;
        PageReading reading = JobPageParser.read(Board.GOVERNMENT, 1, html, "https://www.governmentjobs.com/jobs");
        assertEquals("https://www.governmentjobs.com/jobs/111/sewer-helper", reading.jobs().get(0).url());
        assertFalse(reading.nextClickable());
    }

    private static String page(boolean last) {
        String next = last
                ? "<li class=\"next next_page disabled page-item\"><a class=\"page-link\" href=\"\">›</a></li>"
                : "<li aria-label=\"Next page\" class=\"next next_page page-item\"><a rel=\"next\" class=\"page-link\" href=\"/jobs/search?page=2\">›</a></li>";
        String rows = last
                ? row("Deputy Clerk", "https://www.jobs.virginia.gov/jobs/deputy-clerk", "Full-Time (Salaried)", "Boydton", "Supreme Court of Virginia", "")
                : row("Senior Tech Squad Support Technician", "https://www.jobs.virginia.gov/jobs/example-one", "Wage (Hourly)", "VCU Main Campus", "Virginia Commonwealth University", "$20.00 hourly")
                + row("Construction Project Manager", "https://www.jobs.virginia.gov/jobs/example-two", "Full-Time (Salaried)", "Richmond", "Dept of Wildlife Resources", "$68,000");
        return """
                <html><body>
                <table class="table"><thead><tr>
                  <th>Title</th><th>Category</th><th>Employment Type</th><th>Location</th><th>Closing date</th><th>Agency</th><th>Hiring Range</th>
                </tr></thead><tbody>
                """ + rows + """
                </tbody></table>
                <nav aria-label="Pagination"><ul class="pagination">
                """ + next + """
                </ul></nav>
                </body></html>
                """;
    }

    private static String row(String title, String url, String type, String location, String agency, String range) {
        return "<tr data-job-url=\"" + url + "\"><td class=\"job-search-results-title\"><a href=\"" + url + "\">" + title + "</a></td>"
                + "<td></td><td><ul><li>" + type + "</li></ul></td><td><ul><li>" + location + "</li></ul></td>"
                + "<td>Dec 11 2026</td><td>" + agency + "</td><td>" + range + "</td></tr>";
    }
}
