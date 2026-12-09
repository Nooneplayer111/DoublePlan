package app.doublepan.server.web;

final class PayloadTooLargeException extends RuntimeException {

    PayloadTooLargeException() {
        super("Request body must not exceed 256KB.");
    }
}
