package obs;

import obs.capture.CaptureService;
import obs.capture.PlaywrightBoardRunner;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.schedule.RunScheduler;
import obs.server.AppServer;
import obs.server.LanAddresses;
import obs.ui.DesktopFrame;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(setting("obs.port", "OBS_PORT", Integer.toString(BuildInfo.PORT)));
        Path databaseFile = Path.of(setting("obs.db", "OBS_DB", "data/govermentvirginiadmvjobs.db"));
        movePreviousDatabase(databaseFile);
        Duration delay = Duration.ofSeconds(Long.parseLong(setting("obs.delaySeconds", "OBS_DELAY_SECONDS", "5")));
        boolean noGui = Boolean.parseBoolean(setting("obs.nogui", "OBS_NOGUI", "false"));

        JobDatabase database = new JobDatabase(databaseFile);
        LogBook logs = new LogBook(database);
        Preferences preferences = new Preferences(database);
        CaptureService capture = new CaptureService(
                database,
                logs,
                PlaywrightBoardRunner.factory(database, logs, Path.of("data", "chrome-profile")),
                delay);
        RunScheduler scheduler = new RunScheduler(preferences, capture, logs);
        AppServer server = new AppServer(preferences, database, logs, capture, scheduler, port, databaseFile);
        server.start();
        scheduler.start();
        String local = "http://127.0.0.1:" + server.port() + "/";
        logs.info("Listening on " + local + " Searches run on the server extension.");
        System.out.println(BuildInfo.NAME + " web version " + BuildInfo.WEB_VERSION);
        System.out.println("This computer: " + local);
        for (String url : LanAddresses.httpUrls(server.port())) {
            System.out.println("PC or tablet: " + url);
            logs.info("PC or tablet: " + url);
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            scheduler.shutdown();
            capture.shutdown();
            server.stop();
            try {
                database.close();
            } catch (Exception ignored) {
                // The process is already leaving.
            }
        }));

        boolean headless = GraphicsEnvironment.isHeadless() || noGui;
        if (!headless) {
            SwingUtilities.invokeLater(() -> DesktopFrame.open(server.port(), database, preferences, capture, logs));
        } else {
            Thread.currentThread().join();
        }
    }

    private static void movePreviousDatabase(Path databaseFile) throws Exception {
        Path previous = databaseFile.resolveSibling("govermentvirginiajdmvobs.db");
        if (Files.exists(databaseFile) || !Files.exists(previous)) {
            return;
        }
        Files.createDirectories(databaseFile.getParent());
        Files.move(previous, databaseFile);
    }

    private static String setting(String property, String env, String fallback) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            value = System.getenv(env);
        }
        return value == null || value.isBlank() ? fallback : value;
    }
}
