package obs.parse;

public final class Texts {
    private Texts() {
    }

    public static String squash(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    public static String clip(String value, int max) {
        String clean = squash(value);
        if (clean.length() <= max) {
            return clean;
        }
        return clean.substring(0, max);
    }

    public static String httpUrl(String value) {
        String clean = squash(value);
        if (clean.startsWith("https://") || clean.startsWith("http://")) {
            return clip(clean, 1000);
        }
        return "";
    }
}
