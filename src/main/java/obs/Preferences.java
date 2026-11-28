package obs;

import obs.db.JobDatabase;
import obs.model.Board;
import obs.model.RunMode;

import java.sql.SQLException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class Preferences {
    public static final int DEFAULT_INTERVAL_MINUTES = 720;
    public static final int MIN_INTERVAL_MINUTES = 60;
    public static final int MAX_INTERVAL_MINUTES = 7 * 24 * 60;

    private final JobDatabase database;

    public Preferences(JobDatabase database) {
        this.database = database;
    }

    public RunMode mode() {
        return RunMode.parse(read("mode", RunMode.MANUAL.name()));
    }

    public void mode(RunMode mode) {
        write("mode", mode.name());
    }

    public int intervalMinutes() {
        try {
            return clampInterval(Integer.parseInt(read("intervalMinutes", Integer.toString(DEFAULT_INTERVAL_MINUTES))));
        } catch (NumberFormatException ex) {
            return DEFAULT_INTERVAL_MINUTES;
        }
    }

    public void intervalMinutes(int minutes) {
        write("intervalMinutes", Integer.toString(clampInterval(minutes)));
    }

    public static int clampInterval(int minutes) {
        return Math.min(MAX_INTERVAL_MINUTES, Math.max(MIN_INTERVAL_MINUTES, minutes));
    }

    public List<Board> boards() {
        try {
            java.util.Optional<String> stored = database.setting("boards");
            if (stored.isEmpty()) {
                return Board.ALL;
            }
            if (stored.get().isBlank()) {
                return List.of();
            }
            List<Board> boards = new ArrayList<>();
            for (String id : stored.get().split(",")) {
                Board board = Board.byId(id.trim());
                if (board != null && !boards.contains(board)) {
                    boards.add(board);
                }
            }
            return List.copyOf(boards);
        } catch (SQLException ex) {
            return Board.ALL;
        }
    }

    public void boards(List<String> ids) {
        List<String> clean = new ArrayList<>();
        for (String id : ids) {
            if (Board.byId(id) != null && !clean.contains(id)) {
                clean.add(id);
            }
        }
        write("boards", String.join(",", clean));
    }

    public Optional<Instant> instant(String key) {
        String raw = read(key, "");
        if (raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Instant.parse(raw));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }

    public void instant(String key, Instant instant) {
        write(key, instant.toString());
    }

    public void clear(String key) {
        write(key, "");
    }

    public String read(String key, String fallback) {
        try {
            return database.setting(key).filter(value -> !value.isBlank()).orElse(fallback);
        } catch (SQLException ex) {
            return fallback;
        }
    }

    public String outcome() {
        return read("run.lastOutcome", "");
    }

    private void write(String key, String value) {
        try {
            database.setSetting(key, value);
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not store " + key, ex);
        }
    }

    public static ZonedDateTime atEastern(Instant instant) {
        return instant.atZone(obs.time.OvernightWindow.ZONE);
    }
}
