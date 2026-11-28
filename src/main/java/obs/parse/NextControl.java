package obs.parse;

import org.jsoup.nodes.Element;

public final class NextControl {
    private NextControl() {
    }

    public static boolean isNextLabel(String raw) {
        String label = Texts.squash(raw);
        if (label.isEmpty() || label.length() > 24) {
            return false;
        }
        return label.equals(">")
                || label.equals("›")
                || label.equals("»")
                || label.equals("→")
                || label.equalsIgnoreCase("next")
                || label.equalsIgnoreCase("next >")
                || label.equalsIgnoreCase("next ›")
                || label.equalsIgnoreCase("next →");
    }

    public static boolean disabled(Element element) {
        if (element == null) {
            return true;
        }
        if (element.hasAttr("disabled")) {
            return true;
        }
        if ("true".equalsIgnoreCase(element.attr("aria-disabled"))) {
            return true;
        }
        Element current = element;
        for (int depth = 0; depth < 4 && current != null; depth++) {
            String cls = current.className();
            if (cls != null && cls.matches("(?i).*\\bdisabled\\b.*")) {
                return true;
            }
            if ("true".equalsIgnoreCase(current.attr("aria-disabled"))) {
                return true;
            }
            current = current.parent();
        }
        return false;
    }
}
