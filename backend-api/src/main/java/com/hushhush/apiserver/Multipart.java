package com.hushhush.apiserver;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Minimal multipart/form-data reader: returns the first file part. */
final class Multipart {
    record Part(String filename, byte[] bytes) {}

    /** Value of the first non-file part with the given form field name, UTF-8, or null. Same boundary rules as firstFile. */
    static String textField(byte[] body, String contentType, String field) {
        int bi = contentType.toLowerCase().indexOf("boundary=");
        if (bi < 0) return null;
        String boundary = contentType.substring(bi + 9).replace("\"", "").trim();
        int semi = boundary.indexOf(';');
        if (semi >= 0) boundary = boundary.substring(0, semi);
        String s = new String(body, StandardCharsets.ISO_8859_1);
        String delim = "--" + boundary;
        int pos = s.indexOf(delim);
        while (pos >= 0) {
            int hdrStart = pos + delim.length();
            if (s.startsWith("--", hdrStart)) break;
            int hdrEnd = s.indexOf("\r\n\r\n", hdrStart);
            if (hdrEnd < 0) break;
            String headers = s.substring(hdrStart, hdrEnd);
            int dataStart = hdrEnd + 4;
            int next = s.indexOf("\r\n" + delim, dataStart);
            if (next < 0) next = s.length();
            if (!headers.contains("filename=\"") && headers.contains("name=\"" + field + "\""))
                return new String(Arrays.copyOfRange(body, dataStart, next), StandardCharsets.UTF_8);
            pos = s.indexOf(delim, next);
        }
        return null;
    }

    static Part firstFile(byte[] body, String contentType) {
        int bi = contentType.toLowerCase().indexOf("boundary=");
        if (bi < 0) throw new IllegalArgumentException("multipart boundary missing");
        String boundary = contentType.substring(bi + 9).replace("\"", "").trim();
        int semi = boundary.indexOf(';');
        if (semi >= 0) boundary = boundary.substring(0, semi);
        String s = new String(body, StandardCharsets.ISO_8859_1);
        String delim = "--" + boundary;
        int pos = s.indexOf(delim);
        while (pos >= 0) {
            int hdrStart = pos + delim.length();
            if (s.startsWith("--", hdrStart)) break;
            int hdrEnd = s.indexOf("\r\n\r\n", hdrStart);
            if (hdrEnd < 0) break;
            String headers = s.substring(hdrStart, hdrEnd);
            int dataStart = hdrEnd + 4;
            int next = s.indexOf("\r\n" + delim, dataStart);
            if (next < 0) next = s.length();
            int fi = headers.indexOf("filename=\"");
            if (fi >= 0) {
                int fe = headers.indexOf('"', fi + 10);
                if (fe < 0) throw new IllegalArgumentException("malformed filename");
                String raw = headers.substring(fi + 10, fe);
                String name = new String(raw.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
                return new Part(name, Arrays.copyOfRange(body, dataStart, next));
            }
            pos = s.indexOf(delim, next);
        }
        throw new IllegalArgumentException("no file part found in multipart body");
    }
}
