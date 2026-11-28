package obs.model;

public enum RunMode {
    MANUAL,
    AUTOMATIC,
    OVERNIGHT,
    POLL;

    public static RunMode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return MANUAL;
        }
        return RunMode.valueOf(raw.trim().toUpperCase());
    }

    public String label() {
        return switch (this) {
            case MANUAL -> "Manual";
            case AUTOMATIC -> "Automatic";
            case OVERNIGHT -> "Overnight";
            case POLL -> "Polling";
        };
    }
}
