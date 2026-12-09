package app.doublepan.server.service;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.api.ApiTypes.DeviceResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.web.ApiException;
import app.doublepan.server.web.Jsons;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class DeviceService {

    private final JdbcClient jdbc;

    public DeviceService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public DeviceResponse register(UUID userId, JsonNode body) {
        Jsons.requireObject(body);
        UUID id = Jsons.requiredUuid(body, "id");
        String displayName = Jsons.requiredText(body, "displayName", 255);
        String platform = Jsons.requiredText(body, "platform", 32);
        if (!"android".equals(platform)) {
            throw ApiException.badRequest("platform must be android.");
        }
        Optional<UUID> owner = jdbc.sql("SELECT user_id FROM devices WHERE id = ?")
                .param(id.toString())
                .query(DeviceService::owner)
                .optional();
        Instant now = Instant.now();
        if (owner.isEmpty()) {
            jdbc.sql(
                            "INSERT INTO devices (id, user_id, display_name, platform, last_seen_at) VALUES (?, ?, ?, ?, ?)")
                    .param(id.toString())
                    .param(userId.toString())
                    .param(displayName)
                    .param(platform)
                    .param(toTimestamp(now))
                    .update();
        } else if (!owner.get().equals(userId)) {
            throw ApiException.conflict("That device is already registered.");
        } else {
            jdbc.sql(
                            "UPDATE devices SET display_name = ?, platform = ?, last_seen_at = ? WHERE id = ? AND user_id = ?")
                    .param(displayName)
                    .param(platform)
                    .param(toTimestamp(now))
                    .param(id.toString())
                    .param(userId.toString())
                    .update();
        }
        return new DeviceResponse(id, displayName, platform, now);
    }

    public boolean ownedBy(UUID userId, UUID deviceId) {
        return jdbc.sql("SELECT 1 FROM devices WHERE id = ? AND user_id = ?")
                .param(deviceId.toString())
                .param(userId.toString())
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    private static UUID owner(ResultSet resultSet, int rowNumber) throws SQLException {
        return UUID.fromString(resultSet.getString("user_id"));
    }
}
