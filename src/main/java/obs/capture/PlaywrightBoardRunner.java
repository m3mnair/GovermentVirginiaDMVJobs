package obs.capture;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.WaitUntilState;
import obs.db.JobDatabase;
import obs.log.LogBook;
import obs.model.Board;
import obs.model.BoardKind;
import obs.model.JobPosting;
import obs.parse.JobPageParser;
import obs.parse.PageReading;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class PlaywrightBoardRunner implements BoardRunner {
    public static final int SAFETY_PAGE_CAP = 4000;
    private static final String MARK_NEXT = """
            () => {
              const isDisabled = (el) => {
                if (!el) return true;
                if (el.disabled || el.getAttribute('aria-disabled') === 'true') return true;
                let node = el;
                for (let i = 0; i < 4 && node; i++) {
                  const cls = String(node.className || '');
                  if (/\\bdisabled\\b/i.test(cls)) return true;
                  if (node.getAttribute && node.getAttribute('aria-disabled') === 'true') return true;
                  node = node.parentElement;
                }
                const style = getComputedStyle(el);
                if (style.display === 'none' || style.visibility === 'hidden') return true;
                const rect = el.getBoundingClientRect();
                return rect.width < 2 || rect.height < 2;
              };
              const labelOf = (el) => ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).replace(/\\s+/g, ' ').trim();
              const isNext = (el) => {
                const label = labelOf(el);
                const rel = (el.getAttribute('rel') || '').toLowerCase();
                const cls = String(el.className || '');
                if (rel === 'next') return true;
                if (/\\bnext\\b/i.test(cls) && !/prev/i.test(cls) && label.length < 24) return true;
                if (/^(>|›|»|→|next|next >|next ›|next →)$/i.test(label)) return true;
                if (/next page/i.test(label) && label.length < 40) return true;
                return false;
              };
              document.querySelectorAll('[data-obs-next]').forEach((el) => el.removeAttribute('data-obs-next'));
              const nodes = [...document.querySelectorAll('a, button')].filter((el) => isNext(el) && !isDisabled(el));
              const el = nodes.length ? nodes[nodes.length - 1] : null;
              if (!el) return false;
              el.setAttribute('data-obs-next', '1');
              return true;
            }
            """;

    private final JobDatabase database;
    private final LogBook logs;
    private final Path profileDir;
    private Playwright playwright;
    private BrowserContext context;
    private Page page;

    public PlaywrightBoardRunner(JobDatabase database, LogBook logs, Path profileDir) {
        this.database = database;
        this.logs = logs;
        this.profileDir = profileDir;
    }

    public static BoardRunnerFactory factory(JobDatabase database, LogBook logs, Path profileDir) {
        return () -> {
            PlaywrightBoardRunner runner = new PlaywrightBoardRunner(database, logs, profileDir);
            runner.open();
            return runner;
        };
    }

    private Path activeProfile;

    public void open() throws Exception {
        Files.createDirectories(profileDir);
        activeProfile = Files.createTempDirectory(profileDir, "run-");
        playwright = Playwright.create();
        BrowserType.LaunchPersistentContextOptions chrome = options().setChannel("chrome");
        try {
            context = playwright.chromium().launchPersistentContext(activeProfile, chrome);
        } catch (RuntimeException chromeFailure) {
            logs.warn("Chrome channel did not open (" + chromeFailure.getMessage() + "). Trying bundled Chromium.");
            context = playwright.chromium().launchPersistentContext(activeProfile, options());
        }
        page = context.pages().isEmpty() ? context.newPage() : context.pages().get(0);
        page.setDefaultTimeout(25_000);
        page.setDefaultNavigationTimeout(45_000);
    }

    private static BrowserType.LaunchPersistentContextOptions options() {
        return new BrowserType.LaunchPersistentContextOptions()
                .setHeadless(true)
                .setViewportSize(1400, 900)
                .setAcceptDownloads(false)
                .setArgs(List.of("--disable-dev-shm-usage", "--no-sandbox", "--disable-gpu"));
    }

    @Override
    public CaptureOutcome capture(Board board, RunContext ctx) throws Exception {
        List<JobPosting> seen = new ArrayList<>();
        String url = board.startUrl();
        int pageNumber = 1;
        if (ctx.resume()) {
            var checkpoint = database.checkpoint(board.id());
            if (checkpoint.isPresent() && checkpoint.get().completed()) {
                Instant updated = Instant.parse(checkpoint.get().updatedAt());
                if (updated.isAfter(Instant.now().minus(Duration.ofHours(12)))) {
                    logs.info(board.name() + " was captured in the last 12 hours. Resume left it as-is.");
                    return CaptureOutcome.skipped();
                }
            }
            if (checkpoint.isPresent() && !checkpoint.get().completed()
                    && checkpoint.get().resumeUrl() != null && !checkpoint.get().resumeUrl().isBlank()) {
                url = checkpoint.get().resumeUrl();
                pageNumber = Math.max(1, checkpoint.get().pageNumber());
                logs.info(board.name() + " resumes at page " + pageNumber + ".");
            }
        } else {
            database.clearCheckpoint(board.id());
        }

        ctx.phase("Opening " + board.name());
        logs.info(board.name() + " opening " + url);
        go(url);
        if (board.kind() == BoardKind.VIRGINIA && pageNumber == 1) {
            clickEmptySearch();
        }
        waitForListings(board);

        int captured = 0;
        String previousSignature = "";
        while (true) {
            if (ctx.shouldStop()) {
                logs.warn(stopMessage(board, pageNumber, ctx));
                return CaptureOutcome.partial(seen);
            }
            database.saveCheckpoint(board.id(), page.url(), pageNumber, false);
            ctx.phase(board.name() + " · page " + pageNumber);
            PageReading reading = readPage(board, pageNumber, ctx);
            if (reading.maintenance()) {
                logs.warn("MAINTENANCE " + board.name() + " " + page.url() + " — " + reading.snippet());
                return CaptureOutcome.partial(seen);
            }
            if (reading.jobs().isEmpty() && !reading.recognized()) {
                logs.warn(board.name() + " page changed or showed no listings. Title: " + page.title()
                        + ". " + reading.snippet());
                return CaptureOutcome.partial(seen);
            }
            seen.addAll(reading.jobs());
            int saved = database.upsertAll(reading.jobs());
            logs.info(board.name() + " page " + pageNumber + ": saved " + saved + " listings.");
            captured++;
            String signature = reading.signature();
            if (!signature.isEmpty() && signature.equals(previousSignature)) {
                logs.warn(board.name() + " repeated the same listings. Stopping so it does not loop.");
                database.saveCheckpoint(board.id(), page.url(), pageNumber, true);
                return CaptureOutcome.partial(seen);
            }
            previousSignature = signature;
            boolean limitReached = ctx.maxPages() > 0 && captured >= ctx.maxPages();
            boolean safety = captured >= SAFETY_PAGE_CAP;
            if (!reading.nextClickable() || limitReached || safety) {
                if (limitReached) {
                    logs.info(board.name() + " stopped at the page limit (" + ctx.maxPages() + ").");
                    return CaptureOutcome.partial(seen);
                }
                if (safety) {
                    logs.warn(board.name() + " stopped at the safety cap of " + SAFETY_PAGE_CAP + " pages.");
                    return CaptureOutcome.partial(seen);
                }
                logs.info(board.name() + " finished. Next is no longer available.");
                database.saveCheckpoint(board.id(), page.url(), pageNumber, true);
                return CaptureOutcome.finished(seen);
            }
            if (!pause(ctx)) {
                logs.warn(stopMessage(board, pageNumber, ctx));
                return CaptureOutcome.partial(seen);
            }
            String beforeUrl = page.url();
            String beforeSnippet = snippet();
            if (!advance(reading.nextHref())) {
                logs.warn(board.name() + " could not open the next page. Stopping.");
                return CaptureOutcome.partial(seen);
            }
            if (page.url().equals(beforeUrl) && snippet().equals(beforeSnippet)) {
                logs.warn(board.name() + " stayed on the same page after Next. Stopping.");
                return CaptureOutcome.partial(seen);
            }
            pageNumber++;
        }
    }

    private PageReading readPage(Board board, int pageNumber, RunContext ctx) {
        PageReading html = JobPageParser.read(board, pageNumber, page.content(), page.url());
        if (board.kind() == BoardKind.DC) {
            List<String> blocks = expandDc(ctx);
            if (!blocks.isEmpty()) {
                List<JobPosting> jobs = JobPageParser.fromPlainBlocks(board, pageNumber, blocks);
                return new PageReading(jobs, true, false, html.nextClickable(), html.nextHref(), pageNumber, html.snippet());
            }
        }
        return html;
    }

    private List<String> expandDc(RunContext ctx) {
        List<String> blocks = new ArrayList<>();
        int idle = 0;
        int safety = 0;
        while (idle < 2 && safety < 80 && !ctx.shouldStop()) {
            safety++;
            int before = blocks.size();
            Object raw = page.evaluate(DC_READ);
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    String text = String.valueOf(item).trim();
                    if (!text.isEmpty() && !blocks.contains(text)) {
                        blocks.add(text);
                    }
                }
            }
            Object clicked = page.evaluate(DC_EXPAND_ONE);
            page.waitForTimeout(350);
            Object scrolled = page.evaluate(DC_SCROLL);
            boolean moved = Boolean.TRUE.equals(clicked) || Boolean.TRUE.equals(scrolled);
            if (blocks.size() == before && !moved) {
                idle++;
            } else {
                idle = 0;
            }
        }
        return blocks;
    }

    private void clickEmptySearch() {
        if (page.locator("#search_control_query_2_0").count() > 0) {
            page.locator("#search_control_query_2_0").fill("");
        }
        if (page.locator("#search_control_button_2_0").count() == 0) {
            logs.info("GovermentVirginiaDMVJobs had no Search button. Reading the listings already on the page.");
            return;
        }
        logs.info("GovermentVirginiaDMVJobs: clicking Search with an empty box.");
        page.locator("#search_control_button_2_0").first().click();
        page.waitForTimeout(800);
        try {
            page.waitForSelector("table tbody tr", new Page.WaitForSelectorOptions().setTimeout(15_000));
        } catch (PlaywrightException ignored) {
            logs.warn("GovermentVirginiaDMVJobs did not show a results table after Search.");
        }
    }

    private void waitForListings(Board board) {
        String selector = switch (board.kind()) {
            case VIRGINIA -> "table tbody tr";
            case CARDS -> "a[href*='/jobs/']";
            case DC -> "body";
        };
        try {
            page.waitForSelector(selector, new Page.WaitForSelectorOptions().setTimeout(12_000));
        } catch (PlaywrightException ignored) {
            // The parser records a layout change if nothing can be read.
        }
    }

    private void go(String url) {
        page.navigate(url, new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(45_000));
    }

    private boolean advance(String href) {
        String beforeUrl = page.url();
        Boolean marked = (Boolean) page.evaluate(MARK_NEXT);
        try {
            if (Boolean.TRUE.equals(marked)) {
                page.locator("[data-obs-next='1']").click();
                page.waitForTimeout(900);
            } else if (href != null && !href.isBlank()) {
                go(href);
            } else {
                return false;
            }
        } catch (PlaywrightException ex) {
            if (href != null && !href.isBlank() && page.url().equals(beforeUrl)) {
                go(href);
            } else {
                return false;
            }
        }
        return true;
    }

    private boolean pause(RunContext ctx) throws InterruptedException {
        long millis = ctx.pageDelay().toMillis();
        long slept = 0;
        while (slept < millis) {
            if (ctx.shouldStop()) {
                return false;
            }
            long step = Math.min(500, millis - slept);
            Thread.sleep(step);
            slept += step;
        }
        return !ctx.shouldStop();
    }

    private String snippet() {
        try {
            String text = page.locator("body").innerText();
            return text == null ? "" : text.substring(0, Math.min(240, text.length()));
        } catch (PlaywrightException ex) {
            return "";
        }
    }

    private static String stopMessage(Board board, int pageNumber, RunContext ctx) {
        if (ctx.stoppedByUser()) {
            return board.name() + " stopped on page " + pageNumber + ".";
        }
        return board.name() + " stopped at 7:00 AM Eastern on page " + pageNumber + ". Listings already saved are kept.";
    }

    @Override
    public void close() {
        try {
            if (context != null) {
                context.close();
            }
        } catch (RuntimeException ignored) {
            // The browser may already be gone.
        }
        try {
            if (playwright != null) {
                playwright.close();
            }
        } catch (RuntimeException ignored) {
            // Driver shutdown is best-effort.
        }
        deleteProfile();
    }

    private void deleteProfile() {
        if (activeProfile == null) {
            return;
        }
        try (var walk = Files.walk(activeProfile)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (java.io.IOException ignored) {
                    // A locked browser file can wait until the next run.
                }
            });
        } catch (java.io.IOException ignored) {
            // The profile folder is under data/ and is not required to start the next run.
        }
    }

    private static final String DC_READ = """
            () => {
              const rows = [];
              const seen = new Set();
              const nodes = [...document.querySelectorAll('div, li, tr, section')];
              for (const el of nodes) {
                const text = (el.innerText || '').trim();
                if (!/Job ID\\s*:/i.test(text) || text.length > 3500) continue;
                const nested = [...el.querySelectorAll('div, li, tr, section')].some((child) => {
                  const childText = (child.innerText || '').trim();
                  return child !== el && childText.length < text.length && /Job ID\\s*:/i.test(childText);
                });
                if (nested) continue;
                const id = (text.match(/Job ID\\s*:\\s*(\\d+)/i) || [null, text.slice(0, 60)])[1];
                if (seen.has(id)) continue;
                seen.add(id);
                rows.push(text);
              }
              return rows;
            }
            """;

    private static final String DC_EXPAND_ONE = """
            () => {
              const rows = [...document.querySelectorAll('div, li, tr')].filter((el) => {
                const text = el.innerText || '';
                return /Job ID\\s*:/i.test(text) && text.length < 1200;
              });
              for (const row of rows) {
                if (row.getAttribute('data-obs-opened') === '1') continue;
                const btn = [...row.querySelectorAll('button, a, [role="button"]')].find((el) => {
                  const label = ((el.getAttribute('aria-label') || '') + ' ' + (el.innerText || '')).toLowerCase();
                  return label.includes('expand') || label.trim() === '>' || label.trim() === '›' || !!el.querySelector('svg');
                });
                if (!btn) continue;
                btn.click();
                row.setAttribute('data-obs-opened', '1');
                return true;
              }
              return false;
            }
            """;

    private static final String DC_SCROLL = """
            () => {
              const scroller = document.scrollingElement || document.documentElement;
              const before = scroller.scrollTop;
              scroller.scrollBy(0, Math.max(400, window.innerHeight * 0.8));
              return scroller.scrollTop > before + 20;
            }
            """;
}
