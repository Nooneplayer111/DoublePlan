package app.doublepan.server.service;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.api.ApiTypes.TransferResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.db.SqlTimes;
import app.doublepan.server.service.FileStore.Stored;
import app.doublepan.server.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class TransferService {

    private final JdbcClient jdbc;
    private final DeviceService devices;
    private final FileStore files;

    public TransferService(JdbcClient jdbc, DeviceService devices, FileStore files) {
        this.jdbc = jdbc;
        this.devices = devices;
        this.files = files;
    }

    public TransferResponse store(UUID userId, HttpServletRequest request) {
        Stored stored;
        try {
            stored = files.save(request.getInputStream(), request.getContentType());
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Upload could not be read.");
        }
        try {
            String deviceText = stored.fields().get("deviceId");
            UUID deviceId = parseDevice(deviceText);
            if (!devices.ownedBy(userId, deviceId)) {
                throw ApiException.badRequest("Register this device before uploading a photo.");
            }
            Instant createdAt = Instant.now();
            jdbc.sql(
                            """
                            INSERT INTO transfers
                                (id, user_id, sender_device_id, original_name, mime, byte_size, disk_path, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            """)
                    .param(stored.id().toString())
                    .param(userId.toString())
                    .param(deviceId.toString())
                    .param(stored.fileName())
                    .param(stored.mime())
                    .param(stored.size())
                    .param(stored.relativeName())
                    .param(toTimestamp(createdAt))
                    .update();
            return new TransferResponse(
                    stored.id(), deviceId, stored.fileName(), stored.mime(), stored.size(), createdAt);
        } catch (RuntimeException exception) {
            deleteQuietly(stored.relativeName());
            throw exception;
        }
    }

    public List<TransferResponse> list(UUID userId) {
        return jdbc.sql(
                        """
                        SELECT id, sender_device_id, original_name, mime, byte_size, created_at
                        FROM transfers
                        WHERE user_id = ?
                        ORDER BY created_at DESC, id
                        """)
                .param(userId.toString())
                .query(TransferService::map)
                .list();
    }

    public void writeContent(UUID userId, UUID id, HttpServletResponse response) throws IOException {
        TransferRow row = requireOwned(userId, id);
        Path path;
        try {
            path = files.resolveStored(row.diskPath());
        } catch (IllegalArgumentException exception) {
            throw ApiException.notFound("Photo was not found.");
        }
        if (path == null) {
            throw ApiException.notFound("Photo was not found.");
        }
        long size = Files.size(path);
        response.setStatus(HttpStatus.OK.value());
        response.setContentType(row.mime());
        response.setContentLengthLong(size);
        response.setHeader("Content-Disposition", "attachment; filename=\"" + row.originalName() + "\"");
        try (InputStream input = Files.newInputStream(path)) {
            input.transferTo(response.getOutputStream());
        }
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        TransferRow row = requireOwned(userId, id);
        jdbc.sql("UPDATE moment_assets SET transfer_id = NULL, disk_path = NULL WHERE transfer_id = ?")
                .param(id.toString())
                .update();
        jdbc.sql("DELETE FROM transfers WHERE id = ? AND user_id = ?")
                .param(id.toString())
                .param(userId.toString())
                .update();
        deleteQuietly(row.diskPath());
    }

    public OwnedTransfer requireForUser(UUID userId, UUID transferId) {
        try {
            TransferRow row = requireOwned(userId, transferId);
            return new OwnedTransfer(row.mime(), row.byteSize(), row.diskPath());
        } catch (ApiException exception) {
            throw ApiException.badRequest("Upload that photo before attaching it.");
        }
    }

    private TransferRow requireOwned(UUID userId, UUID id) {
        Optional<TransferRow> row = jdbc.sql(
                        """
                        SELECT id, sender_device_id, original_name, mime, byte_size, disk_path, created_at
                        FROM transfers
                        WHERE id = ? AND user_id = ?
                        """)
                .param(id.toString())
                .param(userId.toString())
                .query(TransferService::mapStored)
                .optional();
        if (row.isEmpty()) {
            throw ApiException.notFound("Photo was not found.");
        }
        return row.get();
    }

    private static UUID parseDevice(String text) {
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("deviceId is required.");
        }
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("deviceId must be a UUID.");
        }
    }

    private void deleteQuietly(String relativeName) {
        try {
            files.delete(relativeName);
        } catch (IOException | IllegalArgumentException exception) {
            // The row is already gone. A leftover file still counts toward the directory cap.
        }
    }

    private static TransferResponse map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new TransferResponse(
                UUID.fromString(resultSet.getString("id")),
                UUID.fromString(resultSet.getString("sender_device_id")),
                resultSet.getString("original_name"),
                resultSet.getString("mime"),
                resultSet.getLong("byte_size"),
                SqlTimes.from(resultSet, "created_at"));
    }

    private static TransferRow mapStored(ResultSet resultSet, int rowNumber) throws SQLException {
        return new TransferRow(
                UUID.fromString(resultSet.getString("id")),
                resultSet.getString("original_name"),
                resultSet.getString("mime"),
                resultSet.getLong("byte_size"),
                resultSet.getString("disk_path"));
    }

    public record OwnedTransfer(String mime, long byteSize, String relativeName) {}

    private record TransferRow(UUID id, String originalName, String mime, long byteSize, String diskPath) {}
}
