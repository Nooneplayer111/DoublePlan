package app.doublepan.server.service;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.api.ApiTypes.AssetResponse;
import app.doublepan.server.api.ApiTypes.MomentResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.db.SqlTimes;
import app.doublepan.server.web.ApiException;
import app.doublepan.server.web.Jsons;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
public class MomentService {

    public static final long MAX_ASSET_BYTES = 16L * 1024 * 1024;

    private static final Set<String> ASSET_FIELDS =
            Set.of("id", "deviceId", "clientAssetId", "mime", "byteSize", "transferId");

    private final JdbcClient jdbc;
    private final DeviceService devices;
    private final TransferService transfers;

    public MomentService(JdbcClient jdbc, DeviceService devices, TransferService transfers) {
        this.jdbc = jdbc;
        this.devices = devices;
        this.transfers = transfers;
    }

    @Transactional
    public MomentResponse create(UUID userId, JsonNode body) {
        Jsons.requireObject(body);
        UUID id = Jsons.requiredUuid(body, "id");
        UUID deviceId = Jsons.requiredUuid(body, "deviceId");
        requireDevice(userId, deviceId);
        String text = Jsons.requiredBody(body);
        Instant takenAt = Jsons.requiredInstant(body, "takenAt");
        Instant updatedAt = Jsons.optionalInstant(body, "updatedAt");
        if (updatedAt == null) {
            updatedAt = Instant.now();
        }
        List<AssetDraft> assets = parseAssets(body, false, deviceId, userId);
        try {
            jdbc.sql(
                            """
                            INSERT INTO moments (id, user_id, device_id, body, taken_at, updated_at, deleted_at)
                            VALUES (?, ?, ?, ?, ?, ?, NULL)
                            """)
                    .param(id.toString())
                    .param(userId.toString())
                    .param(deviceId.toString())
                    .param(text)
                    .param(toTimestamp(takenAt))
                    .param(toTimestamp(updatedAt))
                    .update();
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("This moment already exists.");
        }
        insertAssets(id, assets);
        return response(id, deviceId, text, takenAt, updatedAt, null, assets);
    }

    @Transactional
    public MomentResponse update(UUID userId, UUID id, JsonNode body) {
        Jsons.requireObject(body);
        MomentRow existing = requireActive(userId, id);
        UUID deviceId = body.has("deviceId") ? Jsons.requiredUuid(body, "deviceId") : existing.deviceId();
        requireDevice(userId, deviceId);
        String text = body.has("body") ? Jsons.requiredBody(body) : existing.body();
        Instant takenAt = body.has("takenAt") ? Jsons.requiredInstant(body, "takenAt") : existing.takenAt();
        Instant updatedAt = stamp(body, existing.updatedAt());
        List<AssetDraft> assets = body.has("assets")
                ? parseAssets(body, true, deviceId, userId)
                : loadAssets(List.of(id)).getOrDefault(id, List.of()).stream()
                        .map(asset -> new AssetDraft(
                                asset.id(),
                                asset.deviceId(),
                                asset.clientAssetId(),
                                asset.mime(),
                                asset.byteSize(),
                                null,
                                asset.transferId()))
                        .toList();
        jdbc.sql(
                        """
                        UPDATE moments
                        SET device_id = ?, body = ?, taken_at = ?, updated_at = ?
                        WHERE id = ? AND user_id = ? AND deleted_at IS NULL
                        """)
                .param(deviceId.toString())
                .param(text)
                .param(toTimestamp(takenAt))
                .param(toTimestamp(updatedAt))
                .param(id.toString())
                .param(userId.toString())
                .update();
        if (body.has("assets")) {
            jdbc.sql("DELETE FROM moment_assets WHERE moment_id = ?").param(id.toString()).update();
            insertAssets(id, assets);
        }
        return response(id, deviceId, text, takenAt, updatedAt, null, assets);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        MomentRow existing = requireActive(userId, id);
        Instant stamp = nextStamp(existing.updatedAt());
        jdbc.sql(
                        """
                        UPDATE moments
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
    public List<MomentResponse> changedSince(UUID userId, Instant since) {
        String sql = since == null
                ? "SELECT * FROM moments WHERE user_id = ? AND deleted_at IS NULL ORDER BY updated_at, id"
                : "SELECT * FROM moments WHERE user_id = ? AND updated_at > ? ORDER BY updated_at, id";
        var query = jdbc.sql(sql).param(userId.toString());
        if (since != null) {
            query = query.param(toTimestamp(since));
        }
        List<MomentRow> rows = query.query(MomentService::mapRow).list();
        Map<UUID, List<AssetResponse>> assets = loadAssets(rows.stream().map(MomentRow::id).toList());
        List<MomentResponse> responses = new ArrayList<>();
        for (MomentRow row : rows) {
            responses.add(new MomentResponse(
                    row.id(),
                    row.deviceId(),
                    row.body(),
                    row.takenAt(),
                    row.updatedAt(),
                    row.deletedAt(),
                    assets.getOrDefault(row.id(), List.of())));
        }
        return responses;
    }

    private void requireDevice(UUID userId, UUID deviceId) {
        if (!devices.ownedBy(userId, deviceId)) {
            throw ApiException.badRequest("Register this device before saving a moment.");
        }
    }

    private List<AssetDraft> parseAssets(JsonNode body, boolean requiredKey, UUID defaultDeviceId, UUID userId) {
        if (!body.has("assets")) {
            if (requiredKey) {
                throw ApiException.badRequest("assets must be an array.");
            }
            return List.of();
        }
        JsonNode node = body.get("assets");
        if (node == null || !node.isArray()) {
            throw ApiException.badRequest("assets must be an array.");
        }
        List<AssetDraft> assets = new ArrayList<>();
        Set<UUID> ids = new HashSet<>();
        Set<String> clientIds = new HashSet<>();
        for (JsonNode asset : node) {
            if (!asset.isObject()) {
                throw ApiException.badRequest("Each asset must be an object.");
            }
            asset.fieldNames().forEachRemaining(field -> {
                if (!ASSET_FIELDS.contains(field)) {
                    throw ApiException.badRequest("Asset metadata only. File bytes are not accepted.");
                }
            });
            UUID id = Jsons.requiredUuid(asset, "id");
            UUID deviceId = Jsons.optionalUuid(asset, "deviceId");
            if (deviceId == null) {
                deviceId = defaultDeviceId;
            } else {
                requireDevice(userId, deviceId);
            }
            String clientAssetId = Jsons.requiredText(asset, "clientAssetId", 255);
            String mime = Jsons.requiredText(asset, "mime", 255);
            long byteSize = byteSize(asset);
            if (!ids.add(id) || !clientIds.add(clientAssetId)) {
                throw ApiException.badRequest("Asset ids must be unique within the moment.");
            }
            UUID transferId = Jsons.optionalUuid(asset, "transferId");
            String diskPath = null;
            if (transferId != null) {
                TransferService.OwnedTransfer owned = transfers.requireForUser(userId, transferId);
                if (!owned.mime().equals(mime) || owned.byteSize() != byteSize) {
                    throw ApiException.badRequest("Attached photo does not match the upload.");
                }
                diskPath = owned.relativeName();
            }
            assets.add(new AssetDraft(id, deviceId, clientAssetId, mime, byteSize, diskPath, transferId));
        }
        return assets;
    }

    private static long byteSize(JsonNode asset) {
        JsonNode node = asset.get("byteSize");
        if (node == null || !node.isIntegralNumber()) {
            throw ApiException.badRequest("byteSize must be a whole number.");
        }
        long value = node.longValue();
        if (value < 0 || value > MAX_ASSET_BYTES) {
            throw ApiException.badRequest("byteSize must be between 0 and 16777216.");
        }
        return value;
    }

    private void insertAssets(UUID momentId, List<AssetDraft> assets) {
        for (AssetDraft asset : assets) {
            jdbc.sql(
                            """
                            INSERT INTO moment_assets
                                (id, moment_id, device_id, client_asset_id, mime, byte_size, disk_path, transfer_id)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            """)
                    .param(asset.id().toString())
                    .param(momentId.toString())
                    .param(asset.deviceId().toString())
                    .param(asset.clientAssetId())
                    .param(asset.mime())
                    .param(asset.byteSize())
                    .param(asset.diskPath())
                    .param(asset.transferId() == null ? null : asset.transferId().toString())
                    .update();
        }
    }

    private Map<UUID, List<AssetResponse>> loadAssets(List<UUID> momentIds) {
        Map<UUID, List<AssetResponse>> grouped = new LinkedHashMap<>();
        if (momentIds.isEmpty()) {
            return grouped;
        }
        String placeholders = String.join(",", momentIds.stream().map(id -> "?").toList());
        var query = jdbc.sql(
                "SELECT id, moment_id, device_id, client_asset_id, mime, byte_size, transfer_id FROM moment_assets WHERE moment_id IN ("
                        + placeholders
                        + ") ORDER BY id");
        for (UUID momentId : momentIds) {
            query = query.param(momentId.toString());
        }
        for (AssetRow row : query.query(MomentService::mapAsset).list()) {
            grouped.computeIfAbsent(row.momentId(), ignored -> new ArrayList<>())
                    .add(new AssetResponse(
                            row.id(), row.deviceId(), row.clientAssetId(), row.mime(), row.byteSize(), row.transferId()));
        }
        return grouped;
    }

    private MomentRow requireActive(UUID userId, UUID id) {
        Optional<MomentRow> row = jdbc.sql(
                        "SELECT * FROM moments WHERE id = ? AND user_id = ? AND deleted_at IS NULL")
                .param(id.toString())
                .param(userId.toString())
                .query(MomentService::mapRow)
                .optional();
        if (row.isEmpty()) {
            throw ApiException.notFound("Moment was not found.");
        }
        return row.get();
    }

    private static MomentResponse response(
            UUID id,
            UUID deviceId,
            String body,
            Instant takenAt,
            Instant updatedAt,
            Instant deletedAt,
            List<AssetDraft> assets) {
        List<AssetResponse> responses = assets.stream()
                .map(asset -> new AssetResponse(
                        asset.id(),
                        asset.deviceId(),
                        asset.clientAssetId(),
                        asset.mime(),
                        asset.byteSize(),
                        asset.transferId()))
                .toList();
        return new MomentResponse(id, deviceId, body, takenAt, updatedAt, deletedAt, responses);
    }

    private static Instant stamp(JsonNode body, Instant previous) {
        if (body.has("updatedAt") && !body.get("updatedAt").isNull()) {
            Instant incoming = Jsons.requiredInstant(body, "updatedAt");
            if (!incoming.isAfter(previous)) {
                throw ApiException.conflict("This moment was updated more recently.");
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

    private static MomentRow mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new MomentRow(
                UUID.fromString(resultSet.getString("id")),
                UUID.fromString(resultSet.getString("device_id")),
                resultSet.getString("body"),
                SqlTimes.from(resultSet, "taken_at"),
                SqlTimes.from(resultSet, "updated_at"),
                SqlTimes.from(resultSet, "deleted_at"));
    }

    private static AssetRow mapAsset(ResultSet resultSet, int rowNumber) throws SQLException {
        return new AssetRow(
                UUID.fromString(resultSet.getString("id")),
                UUID.fromString(resultSet.getString("moment_id")),
                UUID.fromString(resultSet.getString("device_id")),
                resultSet.getString("client_asset_id"),
                resultSet.getString("mime"),
                resultSet.getLong("byte_size"),
                resultSet.getString("transfer_id") == null
                        ? null
                        : UUID.fromString(resultSet.getString("transfer_id")));
    }

    private record MomentRow(
            UUID id, UUID deviceId, String body, Instant takenAt, Instant updatedAt, Instant deletedAt) {}

    private record AssetDraft(
            UUID id,
            UUID deviceId,
            String clientAssetId,
            String mime,
            long byteSize,
            String diskPath,
            UUID transferId) {}

    private record AssetRow(
            UUID id,
            UUID momentId,
            UUID deviceId,
            String clientAssetId,
            String mime,
            long byteSize,
            UUID transferId) {}
}
