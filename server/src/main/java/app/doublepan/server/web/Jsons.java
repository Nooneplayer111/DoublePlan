package app.doublepan.server.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

public final class Jsons {

    private Jsons() {}

    public static void requireObject(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.badRequest("Request body must be a JSON object.");
        }
    }

    public static String username(JsonNode body) {
        String value = requiredText(body, "username", 255);
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.badRequest("username contains invalid characters.");
        }
        return value;
    }

    public static String password(JsonNode body) {
        requireObject(body);
        JsonNode node = body.get("password");
        if (node == null || node.isNull() || !node.isTextual()) {
            throw ApiException.badRequest("password is required.");
        }
        String value = node.asText();
        if (value.length() < 8) {
            throw ApiException.badRequest("password must be at least 8 characters.");
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw ApiException.badRequest("password must be at most 72 bytes.");
        }
        return value;
    }

    public static String requiredText(JsonNode body, String field, int max) {
        requireObject(body);
        JsonNode node = body.get(field);
        if (node == null || node.isNull() || !node.isTextual()) {
            throw ApiException.badRequest(field + " is required.");
        }
        String value = node.asText().trim();
        if (value.isEmpty()) {
            throw ApiException.badRequest(field + " is required.");
        }
        if (value.length() > max) {
            throw ApiException.badRequest(field + " is too long.");
        }
        return value;
    }

    public static String requiredBody(JsonNode body) {
        requireObject(body);
        JsonNode node = body.get("body");
        if (node == null || node.isNull() || !node.isTextual()) {
            throw ApiException.badRequest("body is required.");
        }
        String value = node.asText();
        if (value.length() > 16_000) {
            throw ApiException.badRequest("body is too long.");
        }
        return value;
    }

    public static String optionalText(JsonNode body, String field, int max) {
        if (body == null || !body.has(field) || body.get(field).isNull()) {
            return null;
        }
        JsonNode node = body.get(field);
        if (!node.isTextual()) {
            throw ApiException.badRequest(field + " must be a string.");
        }
        String value = node.asText().trim();
        if (value.length() > max) {
            throw ApiException.badRequest(field + " is too long.");
        }
        return value.isEmpty() ? null : value;
    }

    public static UUID requiredUuid(JsonNode body, String field) {
        requireObject(body);
        if (!body.has(field) || body.get(field).isNull()) {
            throw ApiException.badRequest(field + " is required.");
        }
        return parseUuid(body.get(field), field);
    }

    public static UUID optionalUuid(JsonNode body, String field) {
        if (body == null || !body.has(field) || body.get(field).isNull()) {
            return null;
        }
        return parseUuid(body.get(field), field);
    }

    public static Instant optionalInstant(JsonNode body, String field) {
        if (body == null || !body.has(field) || body.get(field).isNull()) {
            return null;
        }
        return parseInstant(body.get(field), field);
    }

    public static Instant requiredInstant(JsonNode body, String field) {
        requireObject(body);
        if (!body.has(field) || body.get(field).isNull()) {
            throw ApiException.badRequest(field + " is required.");
        }
        return parseInstant(body.get(field), field);
    }

    private static UUID parseUuid(JsonNode node, String field) {
        if (!node.isTextual()) {
            throw ApiException.badRequest(field + " must be a UUID.");
        }
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest(field + " must be a UUID.");
        }
    }

    private static Instant parseInstant(JsonNode node, String field) {
        if (!node.isTextual()) {
            throw ApiException.badRequest(field + " must be an ISO-8601 UTC instant.");
        }
        try {
            return Instant.parse(node.asText());
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(field + " must be an ISO-8601 UTC instant.");
        }
    }
}
