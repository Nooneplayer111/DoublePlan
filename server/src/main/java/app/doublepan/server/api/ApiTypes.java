package app.doublepan.server.api;

import com.fasterxml.jackson.annotation.JsonInclude;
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AssetResponse(
            UUID id, UUID deviceId, String clientAssetId, String mime, long byteSize, UUID transferId) {}

    public record TransferResponse(
            UUID id, UUID senderDeviceId, String originalName, String mime, long byteSize, Instant createdAt) {}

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
