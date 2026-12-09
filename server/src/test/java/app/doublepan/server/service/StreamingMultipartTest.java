package app.doublepan.server.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.doublepan.server.web.PayloadTooLargeException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StreamingMultipartTest {

    @Test
    void streamsTheFileWithoutCollectingIt() throws Exception {
        byte[] photo = "hello-photo".getBytes(StandardCharsets.UTF_8);
        byte[] body = multipart("bound", "11111111-1111-1111-1111-111111111111", "a/../../b.jpg", photo);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        StreamingMultipart.Upload upload = StreamingMultipart.read(
                new ByteArrayInputStream(body), "multipart/form-data; boundary=bound", file);
        assertThat(file.toByteArray()).isEqualTo(photo);
        assertThat(upload.fileName()).isEqualTo("b.jpg");
        assertThat(upload.fields().get("deviceId")).isEqualTo("11111111-1111-1111-1111-111111111111");
        assertThat(upload.size()).isEqualTo(photo.length);
    }

    @Test
    void rejectsAFileOver16Mb() {
        byte[] head = head("bound", "11111111-1111-1111-1111-111111111111").getBytes(StandardCharsets.UTF_8);
        byte[] tail = "\r\n--bound--\r\n".getBytes(StandardCharsets.UTF_8);
        CountingOutput file = new CountingOutput();
        assertThatThrownBy(() -> StreamingMultipart.read(
                        new java.io.SequenceInputStream(
                                new java.io.SequenceInputStream(
                                        new ByteArrayInputStream(head),
                                        new RepeatingStream(StreamingMultipart.MAX_FILE_BYTES + 1)),
                                new ByteArrayInputStream(tail)),
                        "multipart/form-data; boundary=bound",
                        file))
                .isInstanceOf(PayloadTooLargeException.class);
        assertThat(file.total).isLessThanOrEqualTo(StreamingMultipart.MAX_FILE_BYTES);
    }

    private static byte[] multipart(String boundary, String deviceId, String filename, byte[] photo) {
        String text = head(boundary, deviceId).replace("photo.bin", filename) + new String(photo, StandardCharsets.UTF_8)
                + "\r\n--" + boundary + "--\r\n";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String head(String boundary, String deviceId) {
        return "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"deviceId\"\r\n\r\n"
                + deviceId + "\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"photo.bin\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n";
    }

    private static final class CountingOutput extends java.io.OutputStream {
        private long total;

        @Override
        public void write(int value) {
            total++;
        }

        @Override
        public void write(byte[] buffer, int offset, int length) {
            total += length;
        }
    }

    private static final class RepeatingStream extends java.io.InputStream {
        private long left;

        private RepeatingStream(long size) {
            this.left = size;
        }

        @Override
        public int read() {
            if (left == 0) {
                return -1;
            }
            left--;
            return 'x';
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            if (left == 0) {
                return -1;
            }
            int count = (int) Math.min(length, left);
            java.util.Arrays.fill(buffer, offset, offset + count, (byte) 'x');
            left -= count;
            return count;
        }
    }
}
