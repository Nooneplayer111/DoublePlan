package app.doublepan.server.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ApiTypes {

    private ApiTypes() {}

    public record AuthResponse(UUID userId, String token) {}

    public record DeviceResponse(UUID id, String displayName, String platform, Instant lastSeenAt) {}

    public record TodoResponse(
            UUID id,
            String title,
            String note,
            Instant dueAt,
            Instant remindAt,
            Instant completedAt,
            Instant updatedAt,
            Instant deletedAt) {}

    public record AssetResponse(UUID id, UUID deviceId, String clientAssetId, String mime, long byteSize) {}

    public record MomentResponse(
            UUID id,
            UUID deviceId,
            String body,
            Instant takenAt,
            Instant updatedAt,
            Instant deletedAt,
            List<AssetResponse> assets) {}

    public record SyncResponse(List<TodoResponse> todos, List<MomentResponse> moments) {}
}
