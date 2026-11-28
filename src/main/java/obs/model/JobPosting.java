package obs.model;

public record JobPosting(
        String boardId,
        String boardName,
        String title,
        String url,
        String category,
        String employmentType,
        String location,
        String closingDate,
        String agency,
        String hiringRange,
        String salary,
        String jobNumber,
        String dateOpened,
        String department,
        String grade,
        String openings,
        String summary,
        int pageNumber) {

    public String dedupeKey() {
        String link = url == null ? "" : url.trim();
        if (!link.isEmpty()) {
            return boardId + "|" + link;
        }
        return boardId + "|" + clean(title) + "|" + clean(jobNumber) + "|" + clean(location);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
