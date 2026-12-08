package app.doublepan.server.service;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.api.ApiTypes.TodoResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.db.SqlTimes;
import app.doublepan.server.web.ApiException;
import app.doublepan.server.web.Jsons;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class TodoService {

    private final JdbcClient jdbc;

    public TodoService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public TodoResponse create(UUID userId, JsonNode body) {
        Jsons.requireObject(body);
        UUID id = Jsons.requiredUuid(body, "id");
        String title = Jsons.requiredText(body, "title", 500);
        String note = Jsons.optionalText(body, "note", 16_000);
        Instant dueAt = Jsons.optionalInstant(body, "dueAt");
        Instant remindAt = Jsons.optionalInstant(body, "remindAt");
        Instant completedAt = Jsons.optionalInstant(body, "completedAt");
        Instant updatedAt = Jsons.optionalInstant(body, "updatedAt");
        if (updatedAt == null) {
            updatedAt = Instant.now();
        }
        try {
            jdbc.sql(
                            """
                            INSERT INTO todos
                                (id, user_id, title, note, due_at, remind_at, completed_at, updated_at, deleted_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL)
                            """)
                    .param(id.toString())
                    .param(userId.toString())
                    .param(title)
                    .param(note)
                    .param(toTimestamp(dueAt))
                    .param(toTimestamp(remindAt))
                    .param(toTimestamp(completedAt))
                    .param(toTimestamp(updatedAt))
                    .update();
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("This todo already exists.");
        }
        return new TodoResponse(id, title, note, dueAt, remindAt, completedAt, updatedAt, null);
    }

    @Transactional
    public TodoResponse update(UUID userId, UUID id, JsonNode body) {
        Jsons.requireObject(body);
        TodoRow existing = requireActive(userId, id);
        String title = body.has("title") ? Jsons.requiredText(body, "title", 500) : existing.title();
        String note = body.has("note") ? Jsons.optionalText(body, "note", 16_000) : existing.note();
        Instant dueAt = body.has("dueAt") ? Jsons.optionalInstant(body, "dueAt") : existing.dueAt();
        Instant remindAt = body.has("remindAt") ? Jsons.optionalInstant(body, "remindAt") : existing.remindAt();
        Instant completedAt =
                body.has("completedAt") ? Jsons.optionalInstant(body, "completedAt") : existing.completedAt();
        Instant updatedAt = stamp(body, existing.updatedAt());
        jdbc.sql(
                        """
                        UPDATE todos
                        SET title = ?, note = ?, due_at = ?, remind_at = ?, completed_at = ?, updated_at = ?
                        WHERE id = ? AND user_id = ? AND deleted_at IS NULL
                        """)
                .param(title)
                .param(note)
                .param(toTimestamp(dueAt))
                .param(toTimestamp(remindAt))
                .param(toTimestamp(completedAt))
                .param(toTimestamp(updatedAt))
                .param(id.toString())
                .param(userId.toString())
                .update();
        return new TodoResponse(id, title, note, dueAt, remindAt, completedAt, updatedAt, null);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        TodoRow existing = requireActive(userId, id);
        Instant stamp = nextStamp(existing.updatedAt());
        jdbc.sql(
                        """
                        UPDATE todos
                        SET deleted_at = ?, updated_at = ?
                        WHERE id = ? AND user_id = ? AND deleted_at IS NULL
                        """)
                .param(toTimestamp(stamp))
                .param(toTimestamp(stamp))
                .param(id.toString())
                .param(userId.toString())
                .update();
    }

    @Transactional(readOnly = true)
    public List<TodoResponse> changedSince(UUID userId, Instant since) {
        String sql = since == null
                ? "SELECT * FROM todos WHERE user_id = ? AND deleted_at IS NULL ORDER BY updated_at, id"
                : "SELECT * FROM todos WHERE user_id = ? AND updated_at > ? ORDER BY updated_at, id";
        var query = jdbc.sql(sql).param(userId.toString());
        if (since != null) {
            query = query.param(toTimestamp(since));
        }
        return query.query(TodoService::mapResponse).list();
    }

    private TodoRow requireActive(UUID userId, UUID id) {
        Optional<TodoRow> row = jdbc.sql("SELECT * FROM todos WHERE id = ? AND user_id = ? AND deleted_at IS NULL")
                .param(id.toString())
                .param(userId.toString())
                .query(TodoService::mapRow)
                .optional();
        if (row.isEmpty()) {
            throw ApiException.notFound("Todo was not found.");
        }
        return row.get();
    }

    private static Instant stamp(JsonNode body, Instant previous) {
        if (body.has("updatedAt") && !body.get("updatedAt").isNull()) {
            Instant incoming = Jsons.requiredInstant(body, "updatedAt");
            if (!incoming.isAfter(previous)) {
                throw ApiException.conflict("This todo was updated more recently.");
            }
            return incoming;
        }
        return nextStamp(previous);
    }

    private static Instant nextStamp(Instant previous) {
        Instant now = Instant.now();
        if (!now.isAfter(previous)) {
            return previous.plusMillis(1);
        }
        return now;
    }

    private static TodoResponse mapResponse(ResultSet resultSet, int rowNumber) throws SQLException {
        TodoRow row = mapRow(resultSet, rowNumber);
        return new TodoResponse(
                row.id(),
                row.title(),
                row.note(),
                row.dueAt(),
                row.remindAt(),
                row.completedAt(),
                row.updatedAt(),
                row.deletedAt());
    }

    private static TodoRow mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new TodoRow(
                UUID.fromString(resultSet.getString("id")),
                resultSet.getString("title"),
                resultSet.getString("note"),
                SqlTimes.from(resultSet, "due_at"),
                SqlTimes.from(resultSet, "remind_at"),
                SqlTimes.from(resultSet, "completed_at"),
                SqlTimes.from(resultSet, "updated_at"),
                SqlTimes.from(resultSet, "deleted_at"));
    }

    private record TodoRow(
            UUID id,
            String title,
            String note,
            Instant dueAt,
            Instant remindAt,
            Instant completedAt,
            Instant updatedAt,
            Instant deletedAt) {}
}
