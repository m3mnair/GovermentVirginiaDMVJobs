package obs.parse;

public final class Maintenance {
    private static final String[] PHRASES = {
            "down for maintenance",
            "scheduled maintenance",
            "under maintenance",
            "temporarily unavailable",
            "we'll be back",
            "we will be back",
            "service unavailable",
            "maintenance mode",
            "site is undergoing"
    };

    private Maintenance() {
    }

    public static boolean looksLike(String title, String body, boolean hasListings) {
        if (hasListings) {
            return false;
        }
        String haystack = (Texts.squash(title) + " " + Texts.squash(body)).toLowerCase();
        for (String phrase : PHRASES) {
            if (haystack.contains(phrase)) {
                return true;
            }
        }
        return false;
    }
}
