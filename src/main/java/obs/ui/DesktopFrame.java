package obs.ui;

import com.formdev.flatlaf.FlatLightLaf;
import obs.BuildInfo;
import obs.Preferences;
import obs.capture.CaptureService;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.RunMode;
import obs.schedule.SchedulePlanner;
import obs.server.LanAddresses;
import obs.time.OvernightWindow;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Font;
import java.net.URI;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

public final class DesktopFrame extends JFrame {
    private final int port;
    private final JobDatabase database;
    private final Preferences preferences;
    private final CaptureService capture;
    private final LogBook logs;
    private final JLabel version = new JLabel();
    private final JLabel extension = new JLabel();
    private final JLabel clock = new JLabel();
    private final JLabel phase = new JLabel();
    private final JTextField limit = new JTextField(6);
    private final JCheckBox resume = new JCheckBox("Resume", true);
    private final JSpinner interval = new JSpinner(new SpinnerNumberModel(720, 60, 10080, 60));
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Board", "Title", "URL", "Location", "Agency", "Closing", "Page"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final List<JCheckBox> boardBoxes = new ArrayList<>();

    private DesktopFrame(int port, JobDatabase database, Preferences preferences, CaptureService capture, LogBook logs) {
        super(BuildInfo.NAME);
        this.port = port;
        this.database = database;
        this.preferences = preferences;
        this.capture = capture;
        this.logs = logs;
        setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        getContentPane().setBackground(new Color(0xEF, 0xE6, 0xD6));
        setLayout(new BorderLayout(12, 12));
        add(header(), BorderLayout.NORTH);
        add(center(), BorderLayout.CENTER);
        add(footer(), BorderLayout.SOUTH);
        pack();
        setSize(1180, 760);
        setLocationRelativeTo(null);
        refresh();
        new Timer(2000, event -> refresh()).start();
    }

    public static void open(int port, JobDatabase database, Preferences preferences, CaptureService capture, LogBook logs) {
        FlatLightLaf.setup();
        UIManager.put("Component.arc", 8);
        DesktopFrame frame = new DesktopFrame(port, database, preferences, capture, logs);
        frame.setVisible(true);
    }

    private JPanel header() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(new Color(0x1A, 0x23, 0x32));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JLabel title = new JLabel(BuildInfo.NAME);
        title.setForeground(new Color(0xFB, 0xF6, 0xEE));
        title.setFont(new Font(Font.SERIF, Font.BOLD, 26));
        JLabel family = new JLabel(BuildInfo.FAMILY + "  ·  public job boards");
        family.setForeground(new Color(0xE4, 0xC9, 0xA8));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(family);
        titles.add(title);
        panel.add(titles, BorderLayout.WEST);
        version.setForeground(Color.WHITE);
        extension.setForeground(new Color(0xD7, 0xE2, 0xD4));
        clock.setForeground(new Color(0xD7, 0xE2, 0xD4));
        JPanel facts = new JPanel();
        facts.setOpaque(false);
        facts.setLayout(new BoxLayout(facts, BoxLayout.Y_AXIS));
        facts.add(version);
        facts.add(extension);
        facts.add(clock);
        panel.add(facts, BorderLayout.EAST);
        return panel;
    }

    private JPanel center() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        panel.add(controls(), BorderLayout.NORTH);
        JTable table = new JTable(model);
        table.setRowHeight(22);
        table.setFillsViewportHeight(true);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        return panel;
    }

    private JPanel controls() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        JPanel modes = new JPanel(new FlowLayout(FlowLayout.LEFT));
        modes.setOpaque(false);
        for (RunMode mode : RunMode.values()) {
            JButton button = new JButton(mode.label());
            button.addActionListener(event -> {
                preferences.mode(mode);
                if (mode == RunMode.AUTOMATIC) {
                    preferences.intervalMinutes(((Number) interval.getValue()).intValue());
                }
                logs.info("Desktop set mode to " + mode.label() + ".");
                refresh();
            });
            modes.add(button);
        }
        modes.add(new JLabel("Automatic interval (minutes)"));
        interval.setValue(preferences.intervalMinutes());
        modes.add(interval);
        panel.add(modes);

        JPanel boards = new JPanel(new FlowLayout(FlowLayout.LEFT));
        boards.setOpaque(false);
        List<String> selected = preferences.boards().stream().map(Board::id).toList();
        for (Board board : Board.ALL) {
            JCheckBox box = new JCheckBox(board.name(), selected.contains(board.id()));
            box.putClientProperty("boardId", board.id());
            boardBoxes.add(box);
            boards.add(box);
        }
        panel.add(boards);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        actions.setOpaque(false);
        JButton run = new JButton("Run");
        run.addActionListener(event -> startRun());
        JButton stop = new JButton("Stop");
        stop.addActionListener(event -> capture.stop());
        JButton web = new JButton("Open web console");
        web.addActionListener(event -> openWeb());
        actions.add(run);
        actions.add(stop);
        actions.add(new JLabel("Page limit"));
        limit.setToolTipText("Empty means follow Next until it disappears");
        actions.add(limit);
        actions.add(resume);
        actions.add(web);
        panel.add(actions);
        phase.setFont(phase.getFont().deriveFont(Font.BOLD));
        panel.add(phase);
        return panel;
    }

    private JPanel footer() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        panel.setOpaque(false);
        JButton delete = new JButton("Delete listings");
        delete.addActionListener(event -> deleteJobs());
        JButton log = new JButton("Log file is in the web console");
        log.addActionListener(event -> openWeb());
        panel.add(delete);
        panel.add(log);
        panel.add(Box.createHorizontalStrut(12));
        panel.add(new JLabel("Not a government site. Port " + port + "."));
        List<String> urls = LanAddresses.httpUrls(port);
        String clients = urls.isEmpty()
                ? "This computer: http://127.0.0.1:" + port + "/"
                : "PC or tablet: " + String.join("  ", urls);
        panel.add(new JLabel(clients));
        return panel;
    }

    private void startRun() {
        List<String> ids = new ArrayList<>();
        for (JCheckBox box : boardBoxes) {
            if (box.isSelected()) {
                ids.add(String.valueOf(box.getClientProperty("boardId")));
            }
        }
        preferences.boards(ids);
        preferences.intervalMinutes(((Number) interval.getValue()).intValue());
        int maxPages = 0;
        String raw = limit.getText().trim();
        if (!raw.isEmpty()) {
            try {
                maxPages = Integer.parseInt(raw);
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Page limit should be a number, or left empty.");
                return;
            }
        }
        if (capture.running()) {
            JOptionPane.showMessageDialog(this, "A run is already in progress.");
            return;
        }
        boolean fromPageOne = preferences.mode() == RunMode.POLL || !resume.isSelected();
        boolean started = capture.start(preferences.mode(), preferences.boards(), maxPages, !fromPageOne);
        if (!started) {
            JOptionPane.showMessageDialog(this, "Could not start. Pick at least one board.");
        }
        refresh();
    }

    private void deleteJobs() {
        int choice = JOptionPane.showConfirmDialog(this,
                "Delete every saved listing? The log stays.",
                "Delete listings",
                JOptionPane.OK_CANCEL_OPTION);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        try {
            int removed = database.deleteAllJobs();
            for (Board board : Board.ALL) {
                database.clearCheckpoint(board.id());
            }
            logs.warn("Deleted " + removed + " listings from the desktop.");
            refresh();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not delete listings.");
        }
    }

    private void openWeb() {
        try {
            Desktop.getDesktop().browse(new URI("http://127.0.0.1:" + port + "/"));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Open http://127.0.0.1:" + port + "/");
        }
    }

    private void refresh() {
        version.setText("Web version " + BuildInfo.WEB_VERSION);
        clock.setText(OvernightWindow.clock(ZonedDateTime.now(OvernightWindow.ZONE))
                + "  ·  " + OvernightWindow.describe(ZonedDateTime.now(OvernightWindow.ZONE)));
        try {
            var beat = database.latestHeartbeat("client");
            if (beat.isEmpty()) {
                extension.setText("Server extension runs searches");
            } else {
                extension.setText("Server extension · client " + beat.get().get("browser"));
            }
            String poll = "";
            if (preferences.mode() == RunMode.POLL) {
                ZonedDateTime now = ZonedDateTime.now(OvernightWindow.ZONE);
                ZonedDateTime morning = preferences.instant("poll.morningAt").map(Preferences::atEastern).orElse(null);
                ZonedDateTime afternoon = preferences.instant("poll.afternoonAt").map(Preferences::atEastern).orElse(null);
                poll = "  ·  " + SchedulePlanner.describePoll(now, SchedulePlanner.nextPoll(now, morning, afternoon));
            }
            Map<String, Object> changes = database.latestChangeSummary();
            String compared = changes.get("detectedAt") == null ? ""
                    : "  ·  last comparison " + changes.get("created") + " new, " + changes.get("updated") + " updated, " + changes.get("removed") + " removed";
            phase.setText(preferences.mode().label() + "  ·  " + capture.phase()
                    + "  ·  " + database.countJobs() + " listings" + compared + poll);
            var page = database.search("", "", 80, 0);
            model.setRowCount(0);
            for (var job : page.jobs()) {
                model.addRow(new Object[]{
                        job.get("boardName"),
                        job.get("title"),
                        job.get("url"),
                        job.get("location"),
                        job.get("agency"),
                        job.get("closingDate"),
                        job.get("pageNumber")
                });
            }
        } catch (Exception ex) {
            phase.setText("Could not refresh the grid.");
        }
    }
}
