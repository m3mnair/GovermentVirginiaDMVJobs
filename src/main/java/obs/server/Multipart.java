package obs.server;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public final class Multipart {
    private Multipart() {
    }

    public static Part firstFile(String contentType, byte[] body) {
        String boundary = boundary(contentType);
        if (boundary == null) {
            throw new IllegalArgumentException("Expected a multipart upload.");
        }
        byte[] marker = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        int start = indexOf(body, marker, 0);
        if (start < 0) {
            throw new IllegalArgumentException("The upload had no parts.");
        }
        start += marker.length;
        if (start + 1 < body.length && body[start] == '\r') {
            start += 2;
        } else if (start < body.length && body[start] == '\n') {
            start += 1;
        }
        int headerEnd = indexOf(body, "\r\n\r\n".getBytes(StandardCharsets.US_ASCII), start);
        int separator = 4;
        if (headerEnd < 0) {
            headerEnd = indexOf(body, "\n\n".getBytes(StandardCharsets.US_ASCII), start);
            separator = 2;
        }
        if (headerEnd < 0) {
            throw new IllegalArgumentException("The upload headers were incomplete.");
        }
        String headers = new String(body, start, headerEnd - start, StandardCharsets.UTF_8);
        int dataStart = headerEnd + separator;
        byte[] closing = ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        int dataEnd = indexOf(body, closing, dataStart);
        if (dataEnd < 0) {
            closing = ("\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
            dataEnd = indexOf(body, closing, dataStart);
        }
        if (dataEnd < 0) {
            throw new IllegalArgumentException("The upload body was incomplete.");
        }
        byte[] data = new byte[dataEnd - dataStart];
        System.arraycopy(body, dataStart, data, 0, data.length);
        return new Part(filename(headers), data);
    }

    private static String boundary(String contentType) {
        if (contentType == null) {
            return null;
        }
        for (String piece : contentType.split(";")) {
            String trimmed = piece.trim();
            if (trimmed.toLowerCase().startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length()).trim();
                if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
                    value = value.substring(1, value.length() - 1);
                }
                return value;
            }
        }
        return null;
    }

    private static String filename(String headers) {
        String lower = headers.toLowerCase();
        int at = lower.indexOf("filename=");
        if (at < 0) {
            return "upload";
        }
        String rest = headers.substring(at + "filename=".length()).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            return end < 0 ? "upload" : rest.substring(1, end);
        }
        int end = rest.indexOf(';');
        if (end < 0) {
            end = rest.indexOf('\n');
        }
        return (end < 0 ? rest : rest.substring(0, end)).trim();
    }

    private static int indexOf(byte[] data, byte[] needle, int from) {
        outer:
        for (int i = Math.max(0, from); i + needle.length <= data.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    public static Map<String, String> headerMap(String contentType) {
        Map<String, String> map = new HashMap<>();
        if (contentType != null) {
            map.put("content-type", contentType);
        }
        return map;
    }

    public record Part(String filename, byte[] data) {
    }
}
