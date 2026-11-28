package obs.db;

import obs.capture.JobDiff;
import obs.model.JobPosting;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class JobDatabase implements AutoCloseable {
    private final Connection connection;

    public JobDatabase(Path file) throws SQLException {
        try {
            if (file.getParent() != null) {
                java.nio.file.Files.createDirectories(file.getParent());
            }
        } catch (java.io.IOException ex) {
            throw new SQLException("Could not create the database folder", ex);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA foreign_keys=ON");
        }
        migrate();
    }

    private void migrate() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS jobs (
                      id INTEGER PRIMARY KEY,
                      board_id TEXT NOT NULL,
                      board_name TEXT NOT NULL,
                      dedupe_key TEXT NOT NULL UNIQUE,
                      title TEXT,
                      url TEXT,
                      category TEXT,
                      employment_type TEXT,
                      location TEXT,
                      closing_date TEXT,
                      agency TEXT,
                      hiring_range TEXT,
                      salary TEXT,
                      job_number TEXT,
                      date_opened TEXT,
                      department TEXT,
                      grade TEXT,
                      openings TEXT,
                      summary TEXT,
                      page_number INTEGER,
                      captured_at TEXT NOT NULL,
                      updated_at TEXT NOT NULL
                    )
                    """);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_jobs_board ON jobs(board_id)");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS settings (
                      key TEXT PRIMARY KEY,
                      value TEXT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS log_lines (
                      id INTEGER PRIMARY KEY,
                      at TEXT NOT NULL,
                      level TEXT NOT NULL,
                      message TEXT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS extension_beats (
                      id INTEGER PRIMARY KEY,
                      at TEXT NOT NULL,
                      version TEXT,
                      browser TEXT,
                      page_url TEXT,
                      page_title TEXT,
                      source TEXT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS job_changes (
                      id INTEGER PRIMARY KEY,
                      detected_at TEXT NOT NULL,
                      slot TEXT NOT NULL,
                      board_id TEXT NOT NULL,
                      board_name TEXT NOT NULL,
                      dedupe_key TEXT NOT NULL,
                      change_type TEXT NOT NULL,
                      title TEXT,
                      url TEXT,
                      detail TEXT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS checkpoints (
                      board_id TEXT PRIMARY KEY,
                      resume_url TEXT,
                      page_number INTEGER,
                      completed INTEGER NOT NULL,
                      updated_at TEXT NOT NULL
                    )
                    """);
            ensureHeartbeatSource(statement);
            statement.executeUpdate("""
                    UPDATE jobs SET board_name = 'GovermentVirginiaDMVJobs'
                    WHERE board_name IN ('GovermentVirginiajobs', 'GovermentVirginiajDMVobs')
                    """);
        }
    }

    private static void ensureHeartbeatSource(Statement statement) throws SQLException {
        try {
            statement.execute("ALTER TABLE extension_beats ADD COLUMN source TEXT");
        } catch (SQLException ex) {
            String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(Locale.ROOT);
            if (!message.contains("duplicate column")) {
                throw ex;
            }
        }
    }

    public synchronized int upsertAll(List<JobPosting> jobs) throws SQLException {
        String now = Instant.now().toString();
        int count = 0;
        String sql = """
                INSERT INTO jobs (
                  board_id, board_name, dedupe_key, title, url, category, employment_type, location,
                  closing_date, agency, hiring_range, salary, job_number, date_opened, department,
                  grade, openings, summary, page_number, captured_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(dedupe_key) DO UPDATE SET
                  board_name=excluded.board_name,
                  title=excluded.title,
                  url=excluded.url,
                  category=excluded.category,
                  employment_type=excluded.employment_type,
                  location=excluded.location,
                  closing_date=excluded.closing_date,
                  agency=excluded.agency,
                  hiring_range=excluded.hiring_range,
                  salary=excluded.salary,
                  job_number=excluded.job_number,
                  date_opened=excluded.date_opened,
                  department=excluded.department,
                  grade=excluded.grade,
                  openings=excluded.openings,
                  summary=excluded.summary,
                  page_number=excluded.page_number,
                  updated_at=excluded.updated_at
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (JobPosting job : jobs) {
                if ((job.title() == null || job.title().isBlank()) && (job.url() == null || job.url().isBlank())
                        && (job.jobNumber() == null || job.jobNumber().isBlank())) {
                    continue;
                }
                int i = 1;
                statement.setString(i++, job.boardId());
                statement.setString(i++, job.boardName());
                statement.setString(i++, job.dedupeKey());
                statement.setString(i++, job.title());
                statement.setString(i++, job.url());
                statement.setString(i++, job.category());
                statement.setString(i++, job.employmentType());
                statement.setString(i++, job.location());
                statement.setString(i++, job.closingDate());
                statement.setString(i++, job.agency());
                statement.setString(i++, job.hiringRange());
                statement.setString(i++, job.salary());
                statement.setString(i++, job.jobNumber());
                statement.setString(i++, job.dateOpened());
                statement.setString(i++, job.department());
                statement.setString(i++, job.grade());
                statement.setString(i++, job.openings());
                statement.setString(i++, job.summary());
                statement.setInt(i++, job.pageNumber());
                statement.setString(i++, now);
                statement.setString(i, now);
                statement.addBatch();
                count++;
            }
            statement.executeBatch();
        }
        return count;
    }

    public synchronized JobPage search(String boardId, String query, int limit, int offset) throws SQLException {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        int safeOffset = Math.max(offset, 0);
        String like = "%" + escapeLike(query == null ? "" : query.trim().toLowerCase(Locale.ROOT)) + "%";
        boolean anyBoard = boardId == null || boardId.isBlank() || "all".equals(boardId);
        String where = (anyBoard ? "1=1" : "board_id = ?") + """
                 AND (
                   lower(title) LIKE ? ESCAPE '\\'
                   OR lower(agency) LIKE ? ESCAPE '\\'
                   OR lower(location) LIKE ? ESCAPE '\\'
                   OR lower(url) LIKE ? ESCAPE '\\'
                   OR lower(department) LIKE ? ESCAPE '\\'
                 )
                """;
        int total;
        try (PreparedStatement count = connection.prepareStatement("SELECT COUNT(*) FROM jobs WHERE " + where)) {
            bindSearch(count, anyBoard, boardId, like);
            try (ResultSet rows = count.executeQuery()) {
                rows.next();
                total = rows.getInt(1);
            }
        }
        List<Map<String, Object>> jobs = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT * FROM jobs WHERE " + where + " ORDER BY board_name, page_number, title LIMIT ? OFFSET ?")) {
            int next = bindSearch(statement, anyBoard, boardId, like);
            statement.setInt(next++, safeLimit);
            statement.setInt(next, safeOffset);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    jobs.add(rowToMap(rows));
                }
            }
        }
        return new JobPage(jobs, total);
    }

    public synchronized List<JobPosting> allJobs() throws SQLException {
        List<JobPosting> jobs = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM jobs ORDER BY board_name, page_number, title")) {
            while (rows.next()) {
                jobs.add(toPosting(rows));
            }
        }
        return jobs;
    }

    public synchronized int countJobs(String boardId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM jobs WHERE board_id = ?")) {
            statement.setString(1, boardId);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    public synchronized int countJobs() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM jobs")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    public synchronized int deleteAllJobs() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            return statement.executeUpdate("DELETE FROM jobs");
        }
    }

    public synchronized List<JobPosting> jobsForBoard(String boardId) throws SQLException {
        List<JobPosting> jobs = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM jobs WHERE board_id = ?")) {
            statement.setString(1, boardId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    jobs.add(toPosting(rows));
                }
            }
        }
        return jobs;
    }

    public synchronized void insertChanges(String detectedAt, String slot, List<JobDiff.Change> changes) throws SQLException {
        if (changes.isEmpty()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO job_changes(detected_at, slot, board_id, board_name, dedupe_key, change_type, title, url, detail)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            for (JobDiff.Change change : changes) {
                statement.setString(1, detectedAt);
                statement.setString(2, slot);
                statement.setString(3, change.boardId());
                statement.setString(4, change.boardName());
                statement.setString(5, change.dedupeKey());
                statement.setString(6, change.type());
                statement.setString(7, change.title());
                statement.setString(8, change.url());
                statement.setString(9, change.detail());
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    DELETE FROM job_changes
                    WHERE id NOT IN (SELECT id FROM job_changes ORDER BY id DESC LIMIT 1000)
                    """);
        }
    }

    public synchronized int deleteKeys(String boardId, List<String> keys) throws SQLException {
        if (keys.isEmpty()) {
            return 0;
        }
        int removed = 0;
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM jobs WHERE board_id = ? AND dedupe_key = ?")) {
            for (String key : keys) {
                statement.setString(1, boardId);
                statement.setString(2, key);
                removed += statement.executeUpdate();
            }
        }
        return removed;
    }

    public synchronized List<Map<String, Object>> recentChanges(int limit) throws SQLException {
        List<Map<String, Object>> changes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT detected_at, slot, board_id, board_name, change_type, title, url, detail
                FROM job_changes ORDER BY id DESC LIMIT ?
                """)) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 200));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Map<String, Object> change = new LinkedHashMap<>();
                    change.put("detectedAt", rows.getString("detected_at"));
                    change.put("slot", rows.getString("slot"));
                    change.put("boardId", rows.getString("board_id"));
                    change.put("boardName", rows.getString("board_name"));
                    change.put("type", rows.getString("change_type"));
                    change.put("title", rows.getString("title"));
                    change.put("url", rows.getString("url"));
                    change.put("detail", rows.getString("detail"));
                    changes.add(change);
                }
            }
        }
        return changes;
    }

    public synchronized Map<String, Object> latestChangeSummary() throws SQLException {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("created", 0);
        summary.put("updated", 0);
        summary.put("removed", 0);
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT slot, detected_at, change_type, COUNT(*) AS n
                     FROM job_changes
                     WHERE detected_at = (SELECT detected_at FROM job_changes ORDER BY id DESC LIMIT 1)
                     GROUP BY slot, detected_at, change_type
                     """)) {
            while (rows.next()) {
                summary.put("slot", rows.getString("slot"));
                summary.put("detectedAt", rows.getString("detected_at"));
                String type = rows.getString("change_type");
                int count = rows.getInt("n");
                if ("NEW".equals(type)) {
                    summary.put("created", count);
                } else if ("UPDATED".equals(type)) {
                    summary.put("updated", count);
                } else if ("REMOVED".equals(type)) {
                    summary.put("removed", count);
                }
            }
        }
        return summary;
    }

    public synchronized void setSetting(String key, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO settings(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.executeUpdate();
        }
    }

    public synchronized Optional<String> setting(String key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            statement.setString(1, key);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.ofNullable(rows.getString(1));
            }
        }
    }

    public synchronized void addLog(String at, String level, String message) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO log_lines(at, level, message) VALUES(?, ?, ?)")) {
            statement.setString(1, at);
            statement.setString(2, level);
            statement.setString(3, message);
            statement.executeUpdate();
        }
    }

    public synchronized List<Map<String, Object>> recentLogs(int limit) throws SQLException {
        List<Map<String, Object>> lines = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, at, level, message FROM log_lines ORDER BY id DESC LIMIT ?")) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 1000));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("id", rows.getLong("id"));
                    line.put("at", rows.getString("at"));
                    line.put("level", rows.getString("level"));
                    line.put("message", rows.getString("message"));
                    lines.add(line);
                }
            }
        }
        return lines;
    }

    public synchronized List<Map<String, Object>> allLogs() throws SQLException {
        List<Map<String, Object>> lines = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT id, at, level, message FROM log_lines ORDER BY id")) {
            while (rows.next()) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("id", rows.getLong("id"));
                line.put("at", rows.getString("at"));
                line.put("level", rows.getString("level"));
                line.put("message", rows.getString("message"));
                lines.add(line);
            }
        }
        return lines;
    }

    public synchronized void addHeartbeat(String at, String version, String browser, String pageUrl, String pageTitle) throws SQLException {
        addHeartbeat(at, version, browser, pageUrl, pageTitle, "client");
    }

    public synchronized void addHeartbeat(String at, String version, String browser, String pageUrl, String pageTitle, String source) throws SQLException {
        String kind = "server".equals(source) ? "server" : "client";
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO extension_beats(at, version, browser, page_url, page_title, source) VALUES(?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, at);
            statement.setString(2, version);
            statement.setString(3, browser);
            statement.setString(4, pageUrl);
            statement.setString(5, pageTitle);
            statement.setString(6, kind);
            statement.executeUpdate();
        }
    }

    public synchronized Optional<Map<String, Object>> latestHeartbeat() throws SQLException {
        return latestHeartbeat("client");
    }

    public synchronized Optional<Map<String, Object>> latestHeartbeat(String source) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT at, version, browser, page_url, page_title, source
                FROM extension_beats
                WHERE COALESCE(source, 'client') = ?
                ORDER BY id DESC LIMIT 1
                """)) {
            statement.setString(1, "server".equals(source) ? "server" : "client");
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                Map<String, Object> beat = new LinkedHashMap<>();
                beat.put("at", rows.getString("at"));
                beat.put("version", rows.getString("version"));
                beat.put("browser", rows.getString("browser"));
                beat.put("pageUrl", rows.getString("page_url"));
                beat.put("pageTitle", rows.getString("page_title"));
                beat.put("source", rows.getString("source"));
                return Optional.of(beat);
            }
        }
    }

    public synchronized void saveCheckpoint(String boardId, String resumeUrl, int pageNumber, boolean completed) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO checkpoints(board_id, resume_url, page_number, completed, updated_at)
                VALUES(?, ?, ?, ?, ?)
                ON CONFLICT(board_id) DO UPDATE SET
                  resume_url=excluded.resume_url,
                  page_number=excluded.page_number,
                  completed=excluded.completed,
                  updated_at=excluded.updated_at
                """)) {
            statement.setString(1, boardId);
            statement.setString(2, resumeUrl);
            statement.setInt(3, pageNumber);
            statement.setInt(4, completed ? 1 : 0);
            statement.setString(5, Instant.now().toString());
            statement.executeUpdate();
        }
    }

    public synchronized Optional<Checkpoint> checkpoint(String boardId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT resume_url, page_number, completed, updated_at FROM checkpoints WHERE board_id = ?")) {
            statement.setString(1, boardId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new Checkpoint(
                        rows.getString("resume_url"),
                        rows.getInt("page_number"),
                        rows.getInt("completed") == 1,
                        rows.getString("updated_at")));
            }
        }
    }

    public synchronized void clearCheckpoint(String boardId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM checkpoints WHERE board_id = ?")) {
            statement.setString(1, boardId);
            statement.executeUpdate();
        }
    }

    public synchronized int importAnotherDatabase(Path file) throws SQLException {
        if (!java.nio.file.Files.isRegularFile(file)) {
            throw new SQLException("Upload was not a database file.");
        }
        int imported;
        try (Connection other = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath())) {
            try (Statement statement = other.createStatement()) {
                statement.execute("PRAGMA query_only=ON");
            }
            List<JobPosting> jobs = new ArrayList<>();
            try (Statement statement = other.createStatement();
                 ResultSet rows = statement.executeQuery("SELECT * FROM jobs")) {
                while (rows.next()) {
                    jobs.add(toPosting(rows));
                }
            }
            deleteAllJobs();
            imported = upsertAll(jobs);
        }
        return imported;
    }

    private static int bindSearch(PreparedStatement statement, boolean anyBoard, String boardId, String like) throws SQLException {
        int i = 1;
        if (!anyBoard) {
            statement.setString(i++, boardId);
        }
        for (int n = 0; n < 5; n++) {
            statement.setString(i++, like);
        }
        return i;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Map<String, Object> rowToMap(ResultSet rows) throws SQLException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", rows.getLong("id"));
        map.put("boardId", rows.getString("board_id"));
        map.put("boardName", rows.getString("board_name"));
        map.put("title", rows.getString("title"));
        map.put("url", rows.getString("url"));
        map.put("category", rows.getString("category"));
        map.put("employmentType", rows.getString("employment_type"));
        map.put("location", rows.getString("location"));
        map.put("closingDate", rows.getString("closing_date"));
        map.put("agency", rows.getString("agency"));
        map.put("hiringRange", rows.getString("hiring_range"));
        map.put("salary", rows.getString("salary"));
        map.put("jobNumber", rows.getString("job_number"));
        map.put("dateOpened", rows.getString("date_opened"));
        map.put("department", rows.getString("department"));
        map.put("grade", rows.getString("grade"));
        map.put("openings", rows.getString("openings"));
        map.put("summary", rows.getString("summary"));
        map.put("pageNumber", rows.getInt("page_number"));
        map.put("capturedAt", rows.getString("captured_at"));
        map.put("updatedAt", rows.getString("updated_at"));
        return map;
    }

    private static JobPosting toPosting(ResultSet rows) throws SQLException {
        return new JobPosting(
                text(rows, "board_id"),
                text(rows, "board_name"),
                text(rows, "title"),
                text(rows, "url"),
                text(rows, "category"),
                text(rows, "employment_type"),
                text(rows, "location"),
                text(rows, "closing_date"),
                text(rows, "agency"),
                text(rows, "hiring_range"),
                text(rows, "salary"),
                text(rows, "job_number"),
                text(rows, "date_opened"),
                text(rows, "department"),
                text(rows, "grade"),
                text(rows, "openings"),
                text(rows, "summary"),
                rows.getInt("page_number"));
    }

    private static String text(ResultSet rows, String column) throws SQLException {
        String value = rows.getString(column);
        return value == null ? "" : value;
    }

    @Override
    public synchronized void close() throws SQLException {
        connection.close();
    }

    public record JobPage(List<Map<String, Object>> jobs, int total) {
    }

    public record Checkpoint(String resumeUrl, int pageNumber, boolean completed, String updatedAt) {
    }
}
