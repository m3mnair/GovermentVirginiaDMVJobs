package obs.parse;

import obs.model.JobPosting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CsvFiles {
    public static final String HEADER = "board_id,board_name,title,url,category,employment_type,location,closing_date,agency,hiring_range,salary,job_number,date_opened,department,grade,openings,summary,page_number";

    private CsvFiles() {
    }

    public static String toCsv(List<JobPosting> jobs) {
        StringBuilder builder = new StringBuilder(HEADER).append('\n');
        for (JobPosting job : jobs) {
            builder.append(cell(job.boardId())).append(',')
                    .append(cell(job.boardName())).append(',')
                    .append(cell(job.title())).append(',')
                    .append(cell(job.url())).append(',')
                    .append(cell(job.category())).append(',')
                    .append(cell(job.employmentType())).append(',')
                    .append(cell(job.location())).append(',')
                    .append(cell(job.closingDate())).append(',')
                    .append(cell(job.agency())).append(',')
                    .append(cell(job.hiringRange())).append(',')
                    .append(cell(job.salary())).append(',')
                    .append(cell(job.jobNumber())).append(',')
                    .append(cell(job.dateOpened())).append(',')
                    .append(cell(job.department())).append(',')
                    .append(cell(job.grade())).append(',')
                    .append(cell(job.openings())).append(',')
                    .append(cell(job.summary())).append(',')
                    .append(job.pageNumber())
                    .append('\n');
        }
        return builder.toString();
    }

    public static List<JobPosting> parse(String csv) {
        List<List<String>> rows = rows(csv);
        if (rows.isEmpty()) {
            return List.of();
        }
        List<String> header = rows.get(0);
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            index.put(header.get(i).trim().toLowerCase(Locale.ROOT), i);
        }
        if (!index.containsKey("title") && !index.containsKey("url")) {
            throw new IllegalArgumentException("The file needs a title or url column.");
        }
        List<JobPosting> jobs = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.stream().allMatch(String::isBlank)) {
                continue;
            }
            String boardId = value(row, index, "board_id", "import");
            String boardName = value(row, index, "board_name", "Imported");
            jobs.add(new JobPosting(
                    boardId,
                    boardName,
                    value(row, index, "title", ""),
                    Texts.httpUrl(value(row, index, "url", "")),
                    value(row, index, "category", ""),
                    value(row, index, "employment_type", ""),
                    value(row, index, "location", ""),
                    value(row, index, "closing_date", ""),
                    value(row, index, "agency", ""),
                    value(row, index, "hiring_range", ""),
                    value(row, index, "salary", ""),
                    value(row, index, "job_number", ""),
                    value(row, index, "date_opened", ""),
                    value(row, index, "department", ""),
                    value(row, index, "grade", ""),
                    value(row, index, "openings", ""),
                    value(row, index, "summary", ""),
                    parseInt(value(row, index, "page_number", "0"))));
        }
        return jobs;
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String value(List<String> row, Map<String, Integer> index, String key, String fallback) {
        Integer at = index.get(key);
        if (at == null || at >= row.size()) {
            return fallback;
        }
        return row.get(at).trim();
    }

    static List<List<String>> rows(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char ch = csv.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(ch);
                }
                continue;
            }
            if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (ch == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (ch != '\r') {
                cell.append(ch);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("The CSV has an unfinished quoted value.");
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    private static String cell(String value) {
        String safe = value == null ? "" : value;
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return '"' + safe.replace("\"", "\"\"") + '"';
        }
        return safe;
    }
}
