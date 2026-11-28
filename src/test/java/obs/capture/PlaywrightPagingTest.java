package obs.capture;

import com.sun.net.httpserver.HttpServer;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.BoardKind;
import obs.model.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaywrightPagingTest {
    @TempDir
    Path temp;

    @Test
    @Timeout(120)
    void clicksSearchThenStopsWhenNextIsDisabled() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer site = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        site.createContext("/jobs/search", exchange -> {
            hits.incrementAndGet();
            String query = exchange.getRequestURI().getQuery();
            int page = query != null && query.contains("page=2") ? 2 : 1;
            byte[] body = html(page).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        site.start();
        try (JobDatabase database = new JobDatabase(temp.resolve("jobs.db"))) {
            LogBook logs = new LogBook(database);
            String start = "http://127.0.0.1:" + site.getAddress().getPort() + "/jobs/search";
            Board board = new Board("virginia", "GovermentVirginiaDMVJobs", start, BoardKind.VIRGINIA);
            try (PlaywrightBoardRunner runner = new PlaywrightBoardRunner(database, logs, temp.resolve("profile"))) {
                runner.open();
                runner.capture(board, new RunContext(RunMode.MANUAL, 5, false, Duration.ZERO, text -> { }));
            }
            assertEquals(3, database.countJobs());
            assertTrue(database.allJobs().stream().anyMatch(job -> job.title().equals("Page Two Role")));
            assertTrue(hits.get() >= 2);
        } finally {
            site.stop(0);
        }
    }

    private static String html(int page) {
        if (page == 1) {
            return """
                    <html><body>
                    <form action="/jobs/search" method="get">
                      <input id="search_control_query_2_0" name="query" value="leave-this-empty">
                      <button type="submit" id="search_control_button_2_0">Search</button>
                    </form>
                    <table class="table"><thead><tr><th>Title</th><th>Location</th><th>Agency</th></tr></thead>
                    <tbody>
                      <tr><td><a href="https://www.jobs.virginia.gov/jobs/one">One</a></td><td>Richmond</td><td>Courts</td></tr>
                      <tr><td><a href="https://www.jobs.virginia.gov/jobs/two">Two</a></td><td>Norfolk</td><td>DGS</td></tr>
                    </tbody></table>
                    <a rel="next" href="/jobs/search?page=2">›</a>
                    </body></html>
                    """;
        }
        return """
                <html><body>
                <table class="table"><thead><tr><th>Title</th><th>Location</th><th>Agency</th></tr></thead>
                <tbody>
                  <tr><td><a href="https://www.jobs.virginia.gov/jobs/three">Page Two Role</a></td><td>Roanoke</td><td>VDOT</td></tr>
                </tbody></table>
                <a rel="next" class="disabled" aria-disabled="true" href="">›</a>
                </body></html>
                """;
    }
}
