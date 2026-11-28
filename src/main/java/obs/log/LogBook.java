package obs.log;

import obs.db.JobDatabase;
import obs.time.OvernightWindow;

import java.sql.SQLException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class LogBook {
    private static final Logger LOGGER = Logger.getLogger("GovermentVirginiaDMVJobs");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");
    private final JobDatabase database;

    public LogBook(JobDatabase database) {
        this.database = database;
    }

    public void info(String message) {
        write("INFO", message);
    }

    public void warn(String message) {
        write("WARN", message);
    }

    public void error(String message) {
        write("ERROR", message);
    }

    public String downloadText() {
        try {
            StringBuilder builder = new StringBuilder();
            builder.append("GovermentVirginiaDMVJobs log").append('\n');
            for (Map<String, Object> line : database.allLogs()) {
                builder.append(line.get("at"))
                        .append("  ")
                        .append(line.get("level"))
                        .append("  ")
                        .append(line.get("message"))
                        .append('\n');
            }
            return builder.toString();
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not read the log", ex);
        }
    }

    public List<Map<String, Object>> recent(int limit) {
        try {
            return database.recentLogs(limit);
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not read the log", ex);
        }
    }

    private void write(String level, String message) {
        String at = FORMAT.format(ZonedDateTime.now(OvernightWindow.ZONE));
        try {
            database.addLog(at, level, message);
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "Could not store a log line", ex);
        }
        LOGGER.info(level + " " + message);
    }
}
