package app.doublepan.server.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;

public final class CurrentUser {

    public static final String USER_ID = "doublepan.userId";
    public static final String TOKEN = "doublepan.token";

    private CurrentUser() {}

    public static UUID require(HttpServletRequest request) {
        Object value = request.getAttribute(USER_ID);
        if (value instanceof UUID userId) {
            return userId;
        }
        throw ApiException.unauthorized("Login is required.");
    }

    public static String token(HttpServletRequest request) {
        Object value = request.getAttribute(TOKEN);
        if (value instanceof String token && !token.isBlank()) {
            return token;
        }
        throw ApiException.unauthorized("Login is required.");
    }
}
