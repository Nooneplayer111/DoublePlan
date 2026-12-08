package app.doublepan.server.service;

import app.doublepan.server.web.ApiException;
import app.doublepan.server.web.PayloadTooLargeException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Reads one multipart body and writes the file part to an output stream.
 * Field values and headers stay in small buffers. The file is never collected into a byte array.
 */
final class StreamingMultipart {

    static final int BUFFER_BYTES = 8 * 1024;
    static final int MAX_FIELD_BYTES = 1024;
    static final int MAX_HEADER_BYTES = 8 * 1024;
    static final long MAX_FILE_BYTES = 16L * 1024 * 1024;

    private final InputStream input;
    private final byte[] delimiter;
    private final byte[] pending = new byte[BUFFER_BYTES + 256];
    private int pendingPos;
    private int pendingLen;

    private StreamingMultipart(InputStream input, String boundary) {
        this.input = input;
        this.delimiter = ("\r\n--" + boundary).getBytes(StandardCharsets.UTF_8);
    }

    static Upload read(InputStream input, String contentType, OutputStream file) throws IOException {
        String boundary = boundary(contentType);
        StreamingMultipart parser = new StreamingMultipart(input, boundary);
        parser.consumeFirstBoundary(boundary);
        Map<String, String> fields = new LinkedHashMap<>();
        String fileName = null;
        String mime = null;
        long size = -1;
        while (true) {
            Map<String, String> headers = parser.headers();
            Disposition disposition = disposition(headers.getOrDefault("content-disposition", ""));
            if (disposition.fileName != null) {
                if (size >= 0) {
                    throw ApiException.badRequest("Send one photo per upload.");
                }
                fileName = disposition.fileName;
                mime = headers.getOrDefault("content-type", "application/octet-stream");
                size = parser.copyUntilDelimiter(file, MAX_FILE_BYTES);
            } else {
                byte[] value = parser.readField();
                fields.put(disposition.name, new String(value, StandardCharsets.UTF_8).trim());
            }
            if (parser.afterDelimiter() == Next.END) {
                break;
            }
        }
        if (size < 0) {
            throw ApiException.badRequest("Photo file is required.");
        }
        if (mime == null || mime.isBlank()) {
            mime = "application/octet-stream";
        }
        mime = mime.split(";", 2)[0].trim();
        if (mime.length() > 255 || mime.indexOf('\r') >= 0 || mime.indexOf('\n') >= 0) {
            throw ApiException.badRequest("mime is invalid.");
        }
        return new Upload(fields, fileName == null ? "photo" : fileName, mime, size);
    }

    static String boundary(String contentType) {
        if (contentType == null) {
            throw ApiException.badRequest("Upload must be multipart/form-data.");
        }
        for (String piece : contentType.split(";")) {
            String trimmed = piece.trim();
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("boundary=")) {
                String value = trimmed.substring("boundary=".length()).trim();
                if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
                    value = value.substring(1, value.length() - 1);
                }
                if (value.isEmpty() || value.length() > 200 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                    throw ApiException.badRequest("Upload boundary is invalid.");
                }
                return value;
            }
        }
        throw ApiException.badRequest("Upload must be multipart/form-data.");
    }

    private void consumeFirstBoundary(String boundary) throws IOException {
        byte[] opener = ("--" + boundary).getBytes(StandardCharsets.UTF_8);
        byte[] seen = readFully(opener.length);
        for (int i = 0; i < opener.length; i++) {
            if (seen[i] != opener[i]) {
                throw ApiException.badRequest("Upload body is not multipart.");
            }
        }
        byte[] lineEnd = readFully(2);
        if (lineEnd[0] != '\r' || lineEnd[1] != '\n') {
            throw ApiException.badRequest("Upload body is not multipart.");
        }
    }

    private Map<String, String> headers() throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        int total = 0;
        while (true) {
            String line = readLine();
            total += line.length();
            if (total > MAX_HEADER_BYTES) {
                throw ApiException.badRequest("Upload headers are too large.");
            }
            if (line.isEmpty()) {
                return headers;
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
        }
    }

    private long copyUntilDelimiter(OutputStream output, long maxBytes) throws IOException {
        long written = 0;
        byte[] buffer = new byte[BUFFER_BYTES];
        while (true) {
            int found = indexOfDelimiter();
            if (found >= 0) {
                written = writeSome(output, pending, pendingPos, found - pendingPos, written, maxBytes);
                pendingPos = found + delimiter.length;
                return written;
            }
            int available = pendingLen - pendingPos;
            int keep = delimiter.length - 1;
            int emit = available - keep;
            if (emit > 0) {
                written = writeSome(output, pending, pendingPos, emit, written, maxBytes);
                pendingPos += emit;
                compact();
            }
            int space = pending.length - pendingLen;
            if (space == 0) {
                compact();
                space = pending.length - pendingLen;
            }
            int count = input.read(buffer, 0, Math.min(buffer.length, space));
            if (count < 0) {
                throw ApiException.badRequest("Upload body ended before the closing boundary.");
            }
            System.arraycopy(buffer, 0, pending, pendingLen, count);
            pendingLen += count;
        }
    }

    private byte[] readField() throws IOException {
        byte[] value = new byte[MAX_FIELD_BYTES + 1];
        int filled = 0;
        while (true) {
            int found = indexOfDelimiter();
            if (found >= 0) {
                int length = found - pendingPos;
                if (filled + length > MAX_FIELD_BYTES) {
                    throw ApiException.badRequest("Upload field is too large.");
                }
                System.arraycopy(pending, pendingPos, value, filled, length);
                filled += length;
                pendingPos = found + delimiter.length;
                byte[] exact = new byte[filled];
                System.arraycopy(value, 0, exact, 0, filled);
                return exact;
            }
            int available = pendingLen - pendingPos;
            int keep = delimiter.length - 1;
            if (available > keep) {
                int emit = available - keep;
                if (filled + emit > MAX_FIELD_BYTES) {
                    throw ApiException.badRequest("Upload field is too large.");
                }
                System.arraycopy(pending, pendingPos, value, filled, emit);
                filled += emit;
                pendingPos += emit;
                compact();
            }
            int count = readIntoPending();
            if (count < 0) {
                throw ApiException.badRequest("Upload body ended before the closing boundary.");
            }
        }
    }

    private Next afterDelimiter() throws IOException {
        ensure(2);
        if (pending[pendingPos] == '-' && pending[pendingPos + 1] == '-') {
            pendingPos += 2;
            return Next.END;
        }
        if (pending[pendingPos] == '\r' && pending[pendingPos + 1] == '\n') {
            pendingPos += 2;
            return Next.PART;
        }
        throw ApiException.badRequest("Upload body is not multipart.");
    }

    private int indexOfDelimiter() {
        int last = pendingLen - delimiter.length;
        for (int i = pendingPos; i <= last; i++) {
            boolean match = true;
            for (int j = 0; j < delimiter.length; j++) {
                if (pending[i + j] != delimiter[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return i;
            }
        }
        return -1;
    }

    private long writeSome(OutputStream output, byte[] data, int offset, int length, long written, long maxBytes)
            throws IOException {
        if (length < 0) {
            throw ApiException.badRequest("Upload body is not multipart.");
        }
        if (written + length > maxBytes) {
            throw new PayloadTooLargeException("Photo must not exceed 16MB.");
        }
        if (length > 0) {
            output.write(data, offset, length);
        }
        return written + length;
    }

    private String readLine() throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int value = readByte();
            if (value < 0) {
                throw ApiException.badRequest("Upload body ended before the closing boundary.");
            }
            if (value == '\n') {
                break;
            }
            if (value != '\r') {
                line.append((char) value);
            }
            if (line.length() > MAX_HEADER_BYTES) {
                throw ApiException.badRequest("Upload headers are too large.");
            }
        }
        return line.toString();
    }

    private int readByte() throws IOException {
        if (pendingPos >= pendingLen) {
            if (readIntoPending() < 0) {
                return -1;
            }
        }
        return pending[pendingPos++] & 0xff;
    }

    private byte[] readFully(int count) throws IOException {
        byte[] data = new byte[count];
        int filled = 0;
        while (filled < count) {
            if (pendingPos >= pendingLen && readIntoPending() < 0) {
                throw ApiException.badRequest("Upload body is not multipart.");
            }
            int chunk = Math.min(count - filled, pendingLen - pendingPos);
            System.arraycopy(pending, pendingPos, data, filled, chunk);
            pendingPos += chunk;
            filled += chunk;
        }
        return data;
    }

    private void ensure(int count) throws IOException {
        while (pendingLen - pendingPos < count) {
            if (readIntoPending() < 0) {
                throw ApiException.badRequest("Upload body is not multipart.");
            }
        }
    }

    private int readIntoPending() throws IOException {
        compact();
        int count = input.read(pending, pendingLen, pending.length - pendingLen);
        if (count > 0) {
            pendingLen += count;
        }
        return count;
    }

    private void compact() {
        if (pendingPos == 0) {
            return;
        }
        int remaining = pendingLen - pendingPos;
        if (remaining > 0) {
            System.arraycopy(pending, pendingPos, pending, 0, remaining);
        }
        pendingLen = remaining;
        pendingPos = 0;
    }

    private static Disposition disposition(String header) {
        String name = parameter(header, "name");
        String fileName = parameter(header, "filename");
        if (name == null || name.isBlank()) {
            throw ApiException.badRequest("Upload field name is required.");
        }
        if (fileName != null) {
            fileName = displayName(fileName);
        }
        return new Disposition(name, fileName);
    }

    private static String parameter(String header, String key) {
        String needle = key + "=\"";
        int start = header.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
        if (start >= 0) {
            int value = start + needle.length();
            int end = header.indexOf('"', value);
            if (end > value) {
                return header.substring(value, end);
            }
        }
        String plain = key + "=";
        int plainAt = header.toLowerCase(Locale.ROOT).indexOf(plain);
        if (plainAt < 0) {
            return null;
        }
        int value = plainAt + plain.length();
        int end = header.indexOf(';', value);
        String raw = header.substring(value, end < 0 ? header.length() : end).trim();
        return raw.isEmpty() ? null : raw;
    }

    static String displayName(String raw) {
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder cleaned = new StringBuilder();
        for (int i = 0; i < name.length() && cleaned.length() < 255; i++) {
            char ch = name.charAt(i);
            if (ch >= 32 && ch != '"' && ch != ';' && ch != '\r' && ch != '\n') {
                cleaned.append(ch);
            }
        }
        return cleaned.length() == 0 ? "photo" : cleaned.toString();
    }

    record Upload(Map<String, String> fields, String fileName, String mime, long size) {}

    private record Disposition(String name, String fileName) {}

    private enum Next {
        PART,
        END
    }
}
