package app.doublepan.server.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestSizeFilter extends OncePerRequestFilter {

    public static final int MAX_BYTES = 256 * 1024;
    public static final long MAX_UPLOAD_BYTES = 16L * 1024 * 1024 + 64L * 1024;
    public static final String TEXT_LIMIT = "Request body must not exceed 256KB.";
    public static final String PHOTO_LIMIT = "Photo must not exceed 16MB.";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean photoUpload = isPhotoUpload(request);
        String type = request.getContentType();
        boolean multipart = type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/");
        if (photoUpload) {
            if (!multipart) {
                HttpErrors.write(
                        response,
                        HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(),
                        "unsupported_media_type",
                        "Upload must be multipart/form-data.");
                return;
            }
            if (request.getContentLengthLong() > MAX_UPLOAD_BYTES) {
                tooLarge(response, PHOTO_LIMIT);
                return;
            }
        } else if (multipart) {
            HttpErrors.write(
                    response,
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(),
                    "unsupported_media_type",
                    "Multipart uploads are not accepted.");
            return;
        } else if (request.getContentLengthLong() > MAX_BYTES) {
            tooLarge(response, TEXT_LIMIT);
            return;
        }
        long limit = photoUpload ? MAX_UPLOAD_BYTES : MAX_BYTES;
        String limitMessage = photoUpload ? PHOTO_LIMIT : TEXT_LIMIT;
        try {
            chain.doFilter(new BoundedRequest(request, limit, limitMessage), response);
        } catch (Exception exception) {
            if (!response.isCommitted() && causedByTooLarge(exception)) {
                tooLarge(response, tooLargeMessage(exception, limitMessage));
                return;
            }
            if (exception instanceof ServletException servletException) {
                throw servletException;
            }
            if (exception instanceof IOException ioException) {
                throw ioException;
            }
            if (exception instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new ServletException(exception);
        }
    }

    private static boolean isPhotoUpload(HttpServletRequest request) {
        return "POST".equalsIgnoreCase(request.getMethod()) && "/api/transfers".equals(request.getRequestURI());
    }

    private static void tooLarge(HttpServletResponse response, String message) throws IOException {
        HttpErrors.write(response, HttpStatus.PAYLOAD_TOO_LARGE.value(), "payload_too_large", message);
    }

    private static String tooLargeMessage(Throwable throwable, String fallback) {
        while (throwable != null) {
            if (throwable instanceof PayloadTooLargeException tooLarge && tooLarge.getMessage() != null) {
                return tooLarge.getMessage();
            }
            throwable = throwable.getCause();
        }
        return fallback;
    }

    private static boolean causedByTooLarge(Throwable throwable) {
        while (throwable != null) {
            if (throwable instanceof PayloadTooLargeException) {
                return true;
            }
            throwable = throwable.getCause();
        }
        return false;
    }

    private static final class BoundedRequest extends HttpServletRequestWrapper {

        private final long limit;
        private final String limitMessage;
        private ServletInputStream stream;
        private BufferedReader reader;

        private BoundedRequest(HttpServletRequest request, long limit, String limitMessage) {
            super(request);
            this.limit = limit;
            this.limitMessage = limitMessage;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (reader != null) {
                throw new IllegalStateException("Reader already used.");
            }
            if (stream == null) {
                stream = new CountingStream(super.getInputStream(), limit, limitMessage);
            }
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (stream != null) {
                throw new IllegalStateException("Stream already used.");
            }
            if (reader == null) {
                Charset charset = getCharacterEncoding() == null
                        ? StandardCharsets.UTF_8
                        : Charset.forName(getCharacterEncoding());
                reader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return reader;
        }
    }

    private static final class CountingStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final long limit;
        private final String limitMessage;
        private long read;

        private CountingStream(ServletInputStream delegate, long limit, String limitMessage) {
            this.delegate = delegate;
            this.limit = limit;
            this.limitMessage = limitMessage;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = delegate.read(buffer, offset, length);
            if (count > 0) {
                count(count);
            }
            return count;
        }

        private void count(int count) {
            read += count;
            if (read > limit) {
                throw new PayloadTooLargeException(limitMessage);
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            delegate.setReadListener(listener);
        }
    }
}
