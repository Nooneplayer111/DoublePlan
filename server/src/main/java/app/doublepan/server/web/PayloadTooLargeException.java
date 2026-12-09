package app.doublepan.server.web;

public final class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }

    public PayloadTooLargeException() {
        this("Request body must not exceed 256KB.");
    }
}
