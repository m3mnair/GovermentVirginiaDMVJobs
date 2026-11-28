package obs.parse;

import obs.model.Board;
import obs.model.JobPosting;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JobPageParser {
    private static final Pattern JOB_LINK = Pattern.compile(".*/jobs/\\d+.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern CAREER_LINK = Pattern.compile(".*/careers/[^/]+/jobs/\\d+.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern JOB_ID = Pattern.compile("(?i)job\\s*id\\s*:\\s*(\\d+)");

    private JobPageParser() {
    }

    public static PageReading read(Board board, int pageNumber, String html, String pageUrl) {
        Document doc = Jsoup.parse(html, pageUrl == null ? board.startUrl() : pageUrl);
        String title = doc.title();
        String body = doc.body() == null ? "" : doc.body().text();
        List<JobPosting> jobs = new ArrayList<>();
        boolean recognized = false;

        Element table = resultsTable(doc);
        if (table != null) {
            recognized = true;
            jobs.addAll(fromTable(board, pageNumber, table, doc));
        }
        if (jobs.isEmpty()) {
            List<JobPosting> cards = fromCards(board, pageNumber, doc);
            if (!cards.isEmpty()) {
                recognized = true;
                jobs.addAll(cards);
            }
        }
        if (jobs.isEmpty()) {
            List<JobPosting> blocks = fromJobIdText(board, pageNumber, doc);
            if (!blocks.isEmpty()) {
                recognized = true;
                jobs.addAll(blocks);
            }
        }

        boolean maintenance = Maintenance.looksLike(title, body, !jobs.isEmpty());
        NextLink next = findNext(doc);
        int current = currentPage(doc);
        String snippet = Texts.clip(body, 500);
        return new PageReading(jobs, recognized, maintenance, next.clickable(), next.href(), current, snippet);
    }

    public static List<JobPosting> fromPlainBlocks(Board board, int pageNumber, List<String> blocks) {
        List<JobPosting> jobs = new ArrayList<>();
        for (String block : blocks) {
            JobPosting job = fromLabeledText(board, pageNumber, block);
            if (job != null) {
                jobs.add(job);
            }
        }
        return jobs;
    }

    private static Element resultsTable(Document doc) {
        for (Element table : doc.select("table")) {
            Element header = table.selectFirst("thead");
            if (header == null) {
                continue;
            }
            String text = header.text().toLowerCase(Locale.ROOT);
            if (text.contains("title") && (text.contains("location") || text.contains("agency") || text.contains("closing"))) {
                return table;
            }
        }
        return null;
    }

    private static List<JobPosting> fromTable(Board board, int pageNumber, Element table, Document doc) {
        List<String> headers = new ArrayList<>();
        for (Element th : table.select("thead th")) {
            headers.add(Texts.squash(th.text()).toLowerCase(Locale.ROOT));
        }
        List<JobPosting> jobs = new ArrayList<>();
        for (Element row : table.select("tbody tr")) {
            List<Element> cells = row.select("td");
            if (cells.isEmpty()) {
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < cells.size() && i < headers.size(); i++) {
                values.put(headers.get(i), cellText(cells.get(i)));
            }
            String title = first(values, "title");
            if (title.isEmpty()) {
                title = cellText(cells.get(0));
            }
            String url = "";
            Element link = row.selectFirst("a[href]");
            if (link != null) {
                url = Texts.httpUrl(link.absUrl("href"));
            }
            if (url.isEmpty()) {
                url = Texts.httpUrl(row.attr("data-job-url"));
            }
            if (title.isEmpty() && url.isEmpty()) {
                continue;
            }
            jobs.add(new JobPosting(
                    board.id(),
                    board.name(),
                    Texts.clip(title, 500),
                    url,
                    first(values, "category"),
                    first(values, "employment type", "job type"),
                    first(values, "location"),
                    first(values, "closing date", "close date", "closing"),
                    first(values, "agency", "department", "organization"),
                    first(values, "hiring range", "salary"),
                    first(values, "salary", "hiring range"),
                    "",
                    "",
                    first(values, "department"),
                    "",
                    "",
                    "",
                    pageNumber));
        }
        return jobs;
    }

    private static List<JobPosting> fromCards(Board board, int pageNumber, Document doc) {
        List<JobPosting> jobs = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Element link : doc.select("a[href]")) {
            String url = Texts.httpUrl(link.absUrl("href"));
            if (url.isEmpty() || url.contains("/jobs/search")) {
                continue;
            }
            if (!JOB_LINK.matcher(url).matches() && !CAREER_LINK.matcher(url).matches()) {
                continue;
            }
            if (seen.contains(url)) {
                continue;
            }
            String title = Texts.squash(link.text());
            if (title.length() < 2 || title.length() > 220) {
                continue;
            }
            seen.add(url);
            Element card = link;
            Element cursor = link.parent();
            for (int depth = 0; depth < 4 && cursor != null; depth++) {
                String parentText = cursor.text();
                if (parentText == null || parentText.length() > 800) {
                    break;
                }
                card = cursor;
                cursor = cursor.parent();
            }
            String cardText = Texts.squash(card.text());
            String employment = "";
            String salary = "";
            String location = "";
            String agency = "";
            String closing = "";
            for (String line : cardText.split("\\n")) {
                String clean = Texts.squash(line);
                if (clean.isEmpty() || clean.equals(title)) {
                    continue;
                }
                String lower = clean.toLowerCase(Locale.ROOT);
                if (salary.isEmpty() && (lower.contains("$") || lower.contains("/hr") || lower.contains("hourly"))) {
                    salary = clean;
                } else if (closing.isEmpty() && (lower.contains("close") || lower.matches(".*\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\\b.*"))) {
                    closing = clean;
                } else if (employment.isEmpty() && (lower.contains("full time") || lower.contains("full-time") || lower.contains("part time") || lower.contains("part-time") || lower.contains("permanent") || lower.contains("temporary"))) {
                    employment = clean;
                } else if (location.isEmpty() && (lower.contains(",") || lower.contains("county") || lower.contains("virginia") || lower.contains("maryland"))) {
                    location = clean;
                } else if (agency.isEmpty()) {
                    agency = clean;
                }
            }
            jobs.add(new JobPosting(
                    board.id(),
                    board.name(),
                    Texts.clip(title, 500),
                    url,
                    "",
                    Texts.clip(employment, 200),
                    Texts.clip(location, 200),
                    Texts.clip(closing, 200),
                    Texts.clip(agency, 200),
                    Texts.clip(salary, 200),
                    Texts.clip(salary, 200),
                    "",
                    "",
                    "",
                    "",
                    "",
                    Texts.clip(cardText, 1000),
                    pageNumber));
        }
        return jobs;
    }

    private static List<JobPosting> fromJobIdText(Board board, int pageNumber, Document doc) {
        List<String> blocks = new ArrayList<>();
        for (Element element : doc.select("div, li, tr, section, article")) {
            String text = element.text();
            if (text == null || !JOB_ID.matcher(text).find() || text.length() > 4000) {
                continue;
            }
            boolean smallerChild = false;
            for (Element child : element.select("div, li, tr, section, article")) {
                String childText = child.text();
                if (child != element && childText != null && childText.length() < text.length() && JOB_ID.matcher(childText).find()) {
                    smallerChild = true;
                    break;
                }
            }
            if (!smallerChild) {
                blocks.add(text);
            }
        }
        return fromPlainBlocks(board, pageNumber, blocks);
    }

    public static JobPosting fromLabeledText(Board board, int pageNumber, String block) {
        String text = block == null ? "" : block.trim();
        if (text.isEmpty()) {
            return null;
        }
        Matcher id = JOB_ID.matcher(text);
        String jobNumber = id.find() ? id.group(1) : "";
        String title = "";
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String clean = Texts.squash(line);
            if (clean.isEmpty() || clean.toLowerCase(Locale.ROOT).startsWith("job id")) {
                continue;
            }
            if (clean.length() > 2 && clean.length() < 180 && !clean.contains(":")) {
                title = clean;
                break;
            }
        }
        if (title.isEmpty()) {
            title = Texts.squash(lines[0]);
        }
        if (title.isEmpty() && jobNumber.isEmpty()) {
            return null;
        }
        String salary = joinMoney(field(text, "Minimum Salary", "Salary"), field(text, "Maximum Salary"));
        return new JobPosting(
                board.id(),
                board.name(),
                Texts.clip(title, 500),
                "",
                "",
                firstNonEmpty(field(text, "Full/Part Time", "Employment Type"), field(text, "Regular/Temporary")),
                field(text, "Location"),
                firstNonEmpty(field(text, "Close Date", "Closing Date"), field(text, "Date Closed")),
                firstNonEmpty(field(text, "Agency"), field(text, "Department")),
                salary,
                salary,
                jobNumber,
                firstNonEmpty(field(text, "Posted Date", "Date Opened"), field(text, "Date Opened")),
                field(text, "Department"),
                field(text, "Grade"),
                field(text, "Available Openings", "Openings"),
                Texts.clip(field(text, "Job Summary", "Summary").isEmpty() ? text : field(text, "Job Summary", "Summary"), 4000),
                pageNumber);
    }

    private static String joinMoney(String min, String max) {
        if (min.isEmpty()) {
            return max;
        }
        if (max.isEmpty() || max.equals(min)) {
            return min;
        }
        return min + " – " + max;
    }

    private static String firstNonEmpty(String a, String b) {
        return a == null || a.isEmpty() ? (b == null ? "" : b) : a;
    }

    static String field(String text, String... labels) {
        String[] lines = text.split("\\r?\\n");
        for (String label : labels) {
            Pattern pattern = Pattern.compile("(?i)" + Pattern.quote(label) + "\\s*:?\\s*(.+)");
            for (String line : lines) {
                Matcher matcher = pattern.matcher(Texts.squash(line));
                if (matcher.find()) {
                    return Texts.clip(matcher.group(1), 400);
                }
            }
            Pattern inline = Pattern.compile("(?i)" + Pattern.quote(label) + "\\s*:\\s*(.+?)(?=\\s{2,}|$)");
            Matcher matcher = inline.matcher(Texts.squash(text));
            if (matcher.find()) {
                return Texts.clip(matcher.group(1), 400);
            }
        }
        return "";
    }

    private static NextLink findNext(Document doc) {
        Element match = null;
        String href = "";
        for (Element element : doc.select("a, button")) {
            String label = Texts.squash(element.attr("aria-label") + " " + element.text());
            boolean byRel = "next".equalsIgnoreCase(element.attr("rel"));
            boolean byClass = element.className().toLowerCase(Locale.ROOT).matches(".*\\bnext\\b.*")
                    && !element.className().toLowerCase(Locale.ROOT).contains("prev");
            boolean byLabel = NextControl.isNextLabel(element.text())
                    || label.toLowerCase(Locale.ROOT).contains("next page")
                    || NextControl.isNextLabel(label);
            if (!byRel && !byClass && !byLabel) {
                continue;
            }
            if (element.text().length() > 30 && !byRel) {
                continue;
            }
            match = element;
            String candidate = element.hasAttr("href") ? element.absUrl("href") : "";
            if (!candidate.isEmpty()) {
                href = Texts.httpUrl(candidate);
            }
        }
        if (match == null) {
            return new NextLink(false, "");
        }
        if (NextControl.disabled(match)) {
            return new NextLink(false, "");
        }
        return new NextLink(true, href);
    }

    private static int currentPage(Document doc) {
        Element current = doc.selectFirst("[aria-current=page]");
        if (current == null) {
            return 0;
        }
        String text = Texts.squash(current.text());
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String cellText(Element cell) {
        List<String> items = new ArrayList<>();
        for (Element li : cell.select("li")) {
            String text = Texts.squash(li.text());
            if (!text.isEmpty()) {
                items.add(text);
            }
        }
        if (!items.isEmpty()) {
            return String.join("; ", items);
        }
        return Texts.squash(cell.text());
    }

    private static String first(Map<String, String> values, String... names) {
        for (String name : names) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                if (entry.getKey().contains(name) && entry.getValue() != null && !entry.getValue().isBlank()) {
                    return Texts.clip(entry.getValue(), 500);
                }
            }
        }
        return "";
    }

    private record NextLink(boolean clickable, String href) {
    }
}
