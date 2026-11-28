package obs.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import obs.BuildInfo;
import obs.Preferences;
import obs.capture.CaptureService;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.JobPosting;
import obs.model.RunMode;
import obs.parse.CsvFiles;
import obs.parse.Texts;
import obs.schedule.RunScheduler;
import obs.schedule.SchedulePlanner;
import obs.time.OvernightWindow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

public final class AppServer {
    private static final int MAX_BODY = 32 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Preferences preferences;
    private final JobDatabase database;
    private final LogBook logs;
    private final CaptureService capture;
    private final RunScheduler scheduler;
    private final int requestedPort;
    private final Path databaseFile;
    private HttpServer server;

    public AppServer(Preferences preferences, JobDatabase database, LogBook logs, CaptureService capture,
                     RunScheduler scheduler, int port, Path databaseFile) {
        this.preferences = preferences;
        this.database = database;
        this.logs = logs;
        this.capture = capture;
        this.scheduler = scheduler;
        this.requestedPort = port;
        this.databaseFile = databaseFile;
    }

    public void start() throws IOException {
        String bind = setting("obs.bind", "OBS_BIND", "0.0.0.0");
        try {
            server = HttpServer.create(new InetSocketAddress(bind, requestedPort), 0);
        } catch (IOException ex) {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", requestedPort), 0);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(8, task -> {
            Thread thread = new Thread(task, "obs-http");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        try {
            if ("GET".equals(method) && (path.equals("/") || path.equals("/index.html") || path.equals("/styles.css")
                    || path.equals("/app.js") || path.equals("/favicon.svg"))) {
                serveStatic(exchange, path);
                return;
            }
            if ("GET".equals(method) && path.equals("/api/health")) {
                sendJson(exchange, 200, JSON.createObjectNode().put("ok", true).put("webVersion", BuildInfo.WEB_VERSION));
                return;
            }
            if ("GET".equals(method) && path.equals("/api/status")) {
                sendJson(exchange, 200, status());
                return;
            }
            if ("GET".equals(method) && path.equals("/api/jobs")) {
                sendJson(exchange, 200, jobs(exchange));
                return;
            }
            if ("GET".equals(method) && path.equals("/api/jobs.csv")) {
                sendBytes(exchange, 200, "text/csv; charset=utf-8",
                        "attachment; filename=\"GovermentVirginiajDMVobs-jobs.csv\"",
                        CsvFiles.toCsv(database.allJobs()).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if ("GET".equals(method) && path.equals("/api/logs")) {
                sendJson(exchange, 200, JSON.valueToTree(logs.recent(200)));
                return;
            }
            if ("GET".equals(method) && path.equals("/api/logs/download")) {
                sendBytes(exchange, 200, "text/plain; charset=utf-8",
                        "attachment; filename=\"GovermentVirginiajDMVobs-log.txt\"",
                        logs.downloadText().getBytes(StandardCharsets.UTF_8));
                return;
            }
            if ("GET".equals(method) && path.equals("/extension.zip")) {
                serveExtensionZip(exchange);
                return;
            }
            if ("GET".equals(method) && path.equals("/api/database/download")) {
                sendBytes(exchange, 200, "application/octet-stream",
                        "attachment; filename=\"GovermentVirginiajDMVobs.db\"",
                        exportDatabase());
                return;
            }
            if (!"POST".equals(method)) {
                sendError(exchange, 404, "That path is not served.");
                return;
            }
            if (!"1".equals(exchange.getRequestHeaders().getFirst("X-Obs-Request"))) {
                sendError(exchange, 403, "This action has to come from the observer.");
                return;
            }
            byte[] body = readBody(exchange);
            String type = exchange.getRequestHeaders().getFirst("Content-Type");
            if (path.equals("/api/extension/heartbeat")) {
                heartbeat(exchange, body);
                return;
            }
            if (type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
                if (path.equals("/api/database/upload")) {
                    uploadDatabase(exchange, type, body);
                    return;
                }
                if (path.equals("/api/database/import")) {
                    importFile(exchange, type, body);
                    return;
                }
            }
            JsonNode json = body.length == 0 ? JSON.createObjectNode() : JSON.readTree(body);
            switch (path) {
                case "/api/run" -> run(exchange, json);
                case "/api/stop" -> {
                    capture.stop();
                    sendJson(exchange, 200, JSON.createObjectNode().put("stopping", true));
                }
                case "/api/mode" -> mode(exchange, json);
                case "/api/boards" -> boards(exchange, json);
                case "/api/database/delete" -> deleteJobs(exchange, json);
                default -> sendError(exchange, 404, "That path is not served.");
            }
        } catch (IllegalArgumentException ex) {
            sendError(exchange, 400, ex.getMessage());
        } catch (Exception ex) {
            sendError(exchange, 500, "The observer hit a problem: " + safe(ex.getMessage()));
        }
    }

    private void run(HttpExchange exchange, JsonNode json) throws IOException {
        if (capture.running()) {
            sendError(exchange, 409, "A run is already in progress.");
            return;
        }
        List<Board> boards = json.has("boards") ? boardsFrom(json) : preferences.boards();
        if (boards.isEmpty()) {
            throw new IllegalArgumentException("Choose a board.");
        }
        preferences.boards(boards.stream().map(Board::id).toList());
        int maxPages = json.path("maxPages").asInt(0);
        if (maxPages < 0 || maxPages > PlaywrightCap()) {
            throw new IllegalArgumentException("Page limit has to be between 0 and " + PlaywrightCap() + ". 0 means until Next is gone.");
        }
        RunMode mode = preferences.mode();
        boolean resume = mode == RunMode.POLL ? false : json.path("resume").asBoolean(true);
        if (!capture.start(mode, boards, maxPages, resume)) {
            sendError(exchange, 409, "A run is already in progress.");
            return;
        }
        sendJson(exchange, 202, JSON.createObjectNode().put("started", true).put("mode", mode.name()));
    }

    private static int PlaywrightCap() {
        return obs.capture.PlaywrightBoardRunner.SAFETY_PAGE_CAP;
    }

    private void mode(HttpExchange exchange, JsonNode json) throws IOException, SQLException {
        RunMode mode = RunMode.parse(json.path("mode").asText("MANUAL"));
        if (json.has("intervalMinutes")) {
            preferences.intervalMinutes(json.path("intervalMinutes").asInt(Preferences.DEFAULT_INTERVAL_MINUTES));
        }
        preferences.mode(mode);
        if (mode == RunMode.AUTOMATIC) {
            scheduler.armAutomatic();
        } else {
            scheduler.disarmAutomatic();
        }
        logs.info("Mode set to " + mode.label() + ".");
        sendJson(exchange, 200, status());
    }

    private void boards(HttpExchange exchange, JsonNode json) throws IOException, SQLException {
        List<String> ids = new ArrayList<>();
        json.path("boards").forEach(node -> ids.add(node.asText()));
        preferences.boards(ids);
        sendJson(exchange, 200, status());
    }

    private void deleteJobs(HttpExchange exchange, JsonNode json) throws IOException, SQLException {
        if (!"DELETE".equals(json.path("confirm").asText())) {
            throw new IllegalArgumentException("Send confirm DELETE to remove the listings.");
        }
        int removed = database.deleteAllJobs();
        for (Board board : Board.ALL) {
            database.clearCheckpoint(board.id());
        }
        logs.warn("Deleted " + removed + " listings from the database.");
        sendJson(exchange, 200, JSON.createObjectNode().put("deleted", removed));
    }

    private void heartbeat(HttpExchange exchange, byte[] body) throws IOException, SQLException {
        JsonNode json = body.length == 0 ? JSON.createObjectNode() : JSON.readTree(body);
        database.addHeartbeat(
                Instant.now().toString(),
                Texts.clip(json.path("version").asText(""), 40),
                Texts.clip(json.path("browser").asText(""), 80),
                Texts.httpUrl(json.path("pageUrl").asText("")),
                Texts.clip(json.path("pageTitle").asText(""), 200),
                "client");
        sendJson(exchange, 200, JSON.createObjectNode().put("ok", true));
    }

    private void uploadDatabase(HttpExchange exchange, String type, byte[] body) throws IOException, SQLException {
        Multipart.Part part = Multipart.firstFile(type, body);
        if (part.data().length < 16 || !new String(part.data(), 0, 15, StandardCharsets.US_ASCII).equals("SQLite format 3")) {
            throw new IllegalArgumentException("Upload a SQLite database file.");
        }
        Path temp = Files.createTempFile("obs-upload-", ".db");
        try {
            Files.write(temp, part.data());
            int imported = database.importAnotherDatabase(temp);
            logs.info("Uploaded a database and loaded " + imported + " listings.");
            sendJson(exchange, 200, JSON.createObjectNode().put("imported", imported));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void importFile(HttpExchange exchange, String type, byte[] body) throws IOException, SQLException {
        Multipart.Part part = Multipart.firstFile(type, body);
        String name = part.filename() == null ? "" : part.filename().toLowerCase(Locale.ROOT);
        List<JobPosting> jobs;
        if (name.endsWith(".json") || looksLikeJson(part.data())) {
            jobs = fromJson(JSON.readTree(part.data()));
        } else {
            jobs = CsvFiles.parse(new String(part.data(), StandardCharsets.UTF_8));
        }
        int saved = database.upsertAll(jobs);
        logs.info("Imported " + saved + " listings.");
        sendJson(exchange, 200, JSON.createObjectNode().put("imported", saved));
    }

    private static boolean looksLikeJson(byte[] data) {
        for (byte value : data) {
            if (value == ' ' || value == '\n' || value == '\r' || value == '\t') {
                continue;
            }
            return value == '[' || value == '{';
        }
        return false;
    }

    private List<JobPosting> fromJson(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("JSON import should be a list of listings.");
        }
        List<JobPosting> jobs = new ArrayList<>();
        for (JsonNode item : node) {
            jobs.add(new JobPosting(
                    text(item, "boardId", "board_id", "import"),
                    text(item, "boardName", "board_name", "Imported"),
                    text(item, "title", "title", ""),
                    Texts.httpUrl(text(item, "url", "url", "")),
                    text(item, "category", "category", ""),
                    text(item, "employmentType", "employment_type", ""),
                    text(item, "location", "location", ""),
                    text(item, "closingDate", "closing_date", ""),
                    text(item, "agency", "agency", ""),
                    text(item, "hiringRange", "hiring_range", ""),
                    text(item, "salary", "salary", ""),
                    text(item, "jobNumber", "job_number", ""),
                    text(item, "dateOpened", "date_opened", ""),
                    text(item, "department", "department", ""),
                    text(item, "grade", "grade", ""),
                    text(item, "openings", "openings", ""),
                    text(item, "summary", "summary", ""),
                    item.path("pageNumber").asInt(item.path("page_number").asInt(0))));
        }
        return jobs;
    }

    private static String text(JsonNode node, String camel, String snake, String fallback) {
        if (node.hasNonNull(camel) && !node.get(camel).asText().isBlank()) {
            return node.get(camel).asText();
        }
        if (node.hasNonNull(snake) && !node.get(snake).asText().isBlank()) {
            return node.get(snake).asText();
        }
        return fallback;
    }

    private byte[] exportDatabase() throws IOException, SQLException {
        Path copy = Files.createTempFile("obs-export-", ".db");
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            String path = copy.toAbsolutePath().toString().replace("'", "''");
            statement.execute("VACUUM INTO '" + path + "'");
            return Files.readAllBytes(copy);
        } finally {
            Files.deleteIfExists(copy);
        }
    }

    private ObjectNode jobs(HttpExchange exchange) throws SQLException {
        Map<String, String> query = query(exchange);
        int limit = parseInt(query.get("limit"), 40);
        int offset = parseInt(query.get("offset"), 0);
        JobDatabase.JobPage page = database.search(query.getOrDefault("board", ""), query.getOrDefault("q", ""), limit, offset);
        ObjectNode node = JSON.createObjectNode();
        node.put("total", page.total());
        node.put("offset", offset);
        node.put("limit", Math.min(Math.max(limit, 1), 200));
        node.set("jobs", JSON.valueToTree(page.jobs()));
        return node;
    }

    private ObjectNode status() throws SQLException {
        ZonedDateTime now = ZonedDateTime.now(OvernightWindow.ZONE);
        ObjectNode node = JSON.createObjectNode();
        node.put("name", BuildInfo.NAME);
        node.put("family", BuildInfo.FAMILY);
        node.put("webVersion", BuildInfo.WEB_VERSION);
        node.put("port", port());
        node.put("localUrl", "http://127.0.0.1:" + port() + "/");
        node.put("searchRunner", "server");
        ArrayNode clients = node.putArray("clients");
        for (String url : LanAddresses.httpUrls(port())) {
            clients.add(url);
        }
        node.put("mode", preferences.mode().name());
        node.put("intervalMinutes", preferences.intervalMinutes());
        node.put("running", capture.running());
        node.put("phase", capture.phase());
        node.put("outcome", preferences.outcome());
        node.put("jobCount", database.countJobs());
        node.put("clock", OvernightWindow.clock(now));
        node.put("zone", OvernightWindow.ZONE.getId());
        node.put("overnightOpen", OvernightWindow.isOpen(now));
        node.put("overnightNote", OvernightWindow.describe(now));
        node.put("now", now.toOffsetDateTime().toString());
        Instant last = preferences.instant("run.lastStartedAt").orElse(null);
        ZonedDateTime lastStarted = last == null ? null : Preferences.atEastern(last);
        Instant notBefore = preferences.instant("schedule.notBefore").orElse(null);
        if (preferences.mode() == RunMode.AUTOMATIC) {
            ZonedDateTime next = SchedulePlanner.nextAutomatic(
                    now,
                    notBefore == null ? null : Preferences.atEastern(notBefore),
                    lastStarted,
                    preferences.intervalMinutes());
            node.put("nextRun", next.toOffsetDateTime().toString());
            node.put("nextRunNote", "Next automatic run " + OvernightWindow.until(now, next) + " from now.");
        } else if (preferences.mode() == RunMode.OVERNIGHT) {
            if (OvernightWindow.isOpen(now)) {
                node.put("nextRunNote", "Window closes at 7:00 AM Eastern.");
            } else {
                node.put("nextRun", OvernightWindow.nextOpen(now).toOffsetDateTime().toString());
                node.put("nextRunNote", OvernightWindow.describe(now));
            }
        } else if (preferences.mode() == RunMode.POLL) {
            ZonedDateTime morning = preferences.instant("poll.morningAt").map(Preferences::atEastern).orElse(null);
            ZonedDateTime afternoon = preferences.instant("poll.afternoonAt").map(Preferences::atEastern).orElse(null);
            ZonedDateTime next = SchedulePlanner.nextPoll(now, morning, afternoon);
            node.put("nextRun", next.toOffsetDateTime().toString());
            node.put("nextRunNote", SchedulePlanner.describePoll(now, next));
        } else {
            node.put("nextRunNote", "Manual mode waits until you press Run.");
        }
        node.set("changeSummary", JSON.valueToTree(database.latestChangeSummary()));
        node.set("changes", JSON.valueToTree(database.recentChanges(20)));
        ArrayNode boards = node.putArray("boards");
        List<String> selected = preferences.boards().stream().map(Board::id).toList();
        for (Board board : Board.ALL) {
            ObjectNode item = boards.addObject();
            item.put("id", board.id());
            item.put("name", board.name());
            item.put("url", board.startUrl());
            item.put("selected", selected.contains(board.id()));
            item.put("jobCount", database.countJobs(board.id()));
            database.checkpoint(board.id()).ifPresent(checkpoint -> {
                item.put("page", checkpoint.pageNumber());
                item.put("completed", checkpoint.completed());
            });
        }
        node.set("extension", extension());
        ArrayNode logLines = node.putArray("logs");
        for (Map<String, Object> line : logs.recent(12)) {
            logLines.add(JSON.valueToTree(line));
        }
        return node;
    }

    private ObjectNode extension() throws SQLException {
        ObjectNode node = JSON.createObjectNode();
        node.put("expectedVersion", BuildInfo.WEB_VERSION);
        node.put("runner", "server");
        node.put("state", "server");
        node.put("label", "Server extension");
        node.put("version", BuildInfo.WEB_VERSION);
        node.put("detail", "The host computer's browser runs every search. A tablet, or a PC with no extension, uses this.");
        ObjectNode serverNode = node.putObject("server");
        serverNode.put("state", "ready");
        serverNode.put("label", "Ready");
        serverNode.put("version", BuildInfo.WEB_VERSION);
        node.set("client", clientExtension(database.latestHeartbeat("client")));
        return node;
    }

    private ObjectNode clientExtension(java.util.Optional<Map<String, Object>> beat) {
        ObjectNode node = JSON.createObjectNode();
        node.put("expectedVersion", BuildInfo.WEB_VERSION);
        if (beat.isEmpty()) {
            node.put("state", "not_seen");
            node.put("label", "Not installed");
            return node;
        }
        Map<String, Object> latest = beat.get();
        Instant at = Instant.parse(String.valueOf(latest.get("at")));
        Duration age = Duration.between(at, Instant.now());
        String state;
        String label;
        if (age.toSeconds() <= 45) {
            state = "connected";
            label = "Connected";
        } else if (age.toMinutes() < 10) {
            state = "quiet";
            label = "Quiet";
        } else {
            state = "stale";
            label = "Stale";
        }
        String version = String.valueOf(latest.get("version"));
        if (!version.isBlank() && !"null".equals(version) && !BuildInfo.WEB_VERSION.equals(version)) {
            state = "mismatch";
            label = "Version differs";
        }
        node.put("state", state);
        node.put("label", label);
        node.put("version", version);
        node.put("browser", String.valueOf(latest.get("browser")));
        node.put("pageUrl", String.valueOf(latest.get("pageUrl")));
        node.put("pageTitle", String.valueOf(latest.get("pageTitle")));
        node.put("seenAt", Preferences.atEastern(at).toOffsetDateTime().toString());
        return node;
    }

    private void serveExtensionZip(HttpExchange exchange) throws IOException {
        Path root = Path.of("extension");
        if (!Files.isDirectory(root)) {
            sendError(exchange, 404, "The extension folder is not next to the program.");
            return;
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer);
             var files = Files.walk(root)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path relative = root.relativize(file);
                if (relative.toString().contains("..")) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry("extension/" + relative.toString().replace('\\', '/')));
                zip.write(Files.readAllBytes(file));
                zip.closeEntry();
            }
        }
        sendBytes(exchange, 200, "application/zip", "attachment; filename=\"GovermentVirginiajDMVobs-extension.zip\"", buffer.toByteArray());
    }

    private static String setting(String property, String env, String fallback) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            value = System.getenv(env);
        }
        return value == null || value.isBlank() ? fallback : value;
    }

    private List<Board> boardsFrom(JsonNode json) {
        List<Board> boards = new ArrayList<>();
        if (!json.has("boards")) {
            return boards;
        }
        json.path("boards").forEach(node -> {
            Board board = Board.byId(node.asText());
            if (board != null) {
                boards.add(board);
            }
        });
        return boards;
    }

    private void serveStatic(HttpExchange exchange, String path) throws IOException {
        String name = switch (path) {
            case "/styles.css" -> "styles.css";
            case "/app.js" -> "app.js";
            case "/favicon.svg" -> "favicon.svg";
            default -> "index.html";
        };
        String type = switch (name) {
            case "styles.css" -> "text/css; charset=utf-8";
            case "app.js" -> "text/javascript; charset=utf-8";
            case "favicon.svg" -> "image/svg+xml";
            default -> "text/html; charset=utf-8";
        };
        byte[] bytes = readResource(name);
        sendBytes(exchange, 200, type, null, bytes);
    }

    private byte[] readResource(String name) throws IOException {
        Path dev = Path.of("src/main/resources/web", name);
        if (Files.isRegularFile(dev)) {
            return Files.readAllBytes(dev);
        }
        try (InputStream input = AppServer.class.getResourceAsStream("/web/" + name)) {
            if (input == null) {
                throw new IOException("Missing " + name);
            }
            return input.readAllBytes();
        }
    }

    private byte[] readBody(HttpExchange exchange) throws IOException {
        int length = 0;
        try (InputStream input = exchange.getRequestBody()) {
            byte[] data = input.readNBytes(MAX_BODY + 1);
            length = data.length;
            if (length > MAX_BODY) {
                throw new IllegalArgumentException("That upload is larger than 32 MB.");
            }
            return data;
        } finally {
            if (length < 0) {
                // keeps the length read visible to the compiler
            }
        }
    }

    private void sendJson(HttpExchange exchange, int status, JsonNode node) throws IOException {
        sendBytes(exchange, status, "application/json; charset=utf-8", null, JSON.writeValueAsBytes(node));
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        ObjectNode node = JSON.createObjectNode();
        node.put("error", message == null ? "Request failed." : message);
        sendJson(exchange, status, node);
    }

    private void sendBytes(HttpExchange exchange, int status, String type, String disposition, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        if (disposition != null) {
            exchange.getResponseHeaders().set("Content-Disposition", disposition);
        }
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> map = new java.util.HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isBlank()) {
            return map;
        }
        for (String piece : raw.split("&")) {
            int eq = piece.indexOf('=');
            if (eq < 0) {
                map.put(decode(piece), "");
            } else {
                map.put(decode(piece.substring(0, eq)), decode(piece.substring(eq + 1)));
            }
        }
        return map;
    }

    private static String decode(String value) {
        return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String safe(String message) {
        if (message == null || message.isBlank()) {
            return "unknown";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}
