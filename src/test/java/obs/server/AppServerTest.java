package obs.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import obs.Preferences;
import obs.capture.BoardRunner;
import obs.capture.CaptureOutcome;
import obs.capture.CaptureService;
import obs.capture.RunContext;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.JobPosting;
import obs.schedule.RunScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppServerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir
    Path temp;
    private JobDatabase database;
    private CaptureService capture;
    private RunScheduler scheduler;
    private AppServer server;
    private HttpClient client;

    @BeforeEach
    void setUp() throws Exception {
        database = new JobDatabase(temp.resolve("jobs.db"));
        LogBook logs = new LogBook(database);
        Preferences preferences = new Preferences(database);
        capture = new CaptureService(database, logs, () -> new BoardRunner() {
            @Override
            public CaptureOutcome capture(Board board, RunContext context) throws Exception {
                context.phase("Saving " + board.name());
                JobPosting job = new JobPosting(
                        board.id(), board.name(), "Records Clerk",
                        "https://www.jobs.virginia.gov/jobs/records-clerk",
                        "Admin", "Full-Time (Salaried)", "Richmond", "Dec 11 2026",
                        "Courts", "$40,000", "$40,000", "", "", "", "", "", "", 1);
                database.upsertAll(List.of(job));
                return CaptureOutcome.finished(List.of(job));
            }

            @Override
            public void close() {
            }
        }, Duration.ZERO);
        scheduler = new RunScheduler(preferences, capture, logs);
        server = new AppServer(preferences, database, logs, capture, scheduler, 0, temp.resolve("jobs.db"));
        server.start();
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() throws Exception {
        scheduler.shutdown();
        capture.shutdown();
        server.stop();
        database.close();
    }

    @Test
    void statusShowsWebVersionAndPort() throws Exception {
        JsonNode status = get("/api/status");
        assertEquals("1.0.0", status.get("webVersion").asText());
        assertEquals("GovermentVirginiajDMVobs", status.get("name").asText());
        assertEquals(server.port(), status.get("port").asInt());
        assertEquals("server", status.get("extension").get("runner").asText());
        assertEquals("not_seen", status.get("extension").get("client").get("state").asText());
        assertTrue(status.get("localUrl").asText().contains("127.0.0.1"));
        assertTrue(getText("/").contains("GovermentVirginiajDMVobs"));
    }

    @Test
    void rejectsARunThatDoesNotComeFromTheObserver() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(url("/api/run"))
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .header("Content-Type", "application/json")
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, response.statusCode());
    }

    @Test
    void runsABoardAndDeletesOnlyWithConfirmation() throws Exception {
        HttpResponse<String> started = post("/api/run", "{\"boards\":[\"virginia\"],\"maxPages\":1,\"resume\":false}");
        assertEquals(202, started.statusCode());
        JsonNode jobs = waitForJobs();
        assertEquals(1, jobs.get("total").asInt());
        assertEquals("https://www.jobs.virginia.gov/jobs/records-clerk", jobs.get("jobs").get(0).get("url").asText());
        assertEquals(400, post("/api/database/delete", "{}").statusCode());
        assertEquals(1, database.countJobs());
        JsonNode deleted = JSON.readTree(post("/api/database/delete", "{\"confirm\":\"DELETE\"}").body());
        assertEquals(1, deleted.get("deleted").asInt());
        assertEquals(0, database.countJobs());
    }

    @Test
    void importsCsvAndShowsTheExtension() throws Exception {
        String boundary = "----obsboundary";
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"jobs.csv\"\r\n"
                + "Content-Type: text/csv\r\n\r\n"
                + "title,url,board_id,board_name,location\r\n"
                + "\"Analyst, Senior\",https://www.governmentjobs.com/jobs/9/analyst,government,Goverment jobs,Fairfax\r\n"
                + "--" + boundary + "--\r\n";
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(url("/api/database/import"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("X-Obs-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals(1, database.countJobs());
        post("/api/extension/heartbeat", "{\"version\":\"1.0.0\",\"browser\":\"Chrome\",\"pageUrl\":\"https://www.jobs.virginia.gov/jobs/search\",\"pageTitle\":\"Search Page\"}");
        JsonNode extension = get("/api/status").get("extension");
        assertEquals("connected", extension.get("client").get("state").asText());
        assertEquals("server", extension.get("runner").asText());
        assertTrue(getText("/api/logs/download").contains("Imported 1 listings"));
    }

    private JsonNode waitForJobs() throws Exception {
        for (int i = 0; i < 40; i++) {
            JsonNode jobs = get("/api/jobs");
            if (jobs.get("total").asInt() > 0) {
                return jobs;
            }
            Thread.sleep(50);
        }
        return get("/api/jobs");
    }

    private JsonNode get(String path) throws Exception {
        return JSON.readTree(getText(path));
    }

    private String getText(String path) throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(url(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        return response.body();
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path))
                .header("Content-Type", "application/json")
                .header("X-Obs-Request", "1")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        return URI.create("http://127.0.0.1:" + server.port() + path);
    }
}
