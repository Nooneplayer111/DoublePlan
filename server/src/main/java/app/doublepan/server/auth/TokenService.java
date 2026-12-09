package app.doublepan.server.auth;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.db.SqlTimes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class TokenService {

    public static final Duration TTL = Duration.ofDays(30);

    private final JdbcClient jdbc;
    private final SecureRandom random = new SecureRandom();

    public TokenService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public String issue(UUID userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(TTL);
        jdbc.sql("INSERT INTO auth_tokens (token_hash, user_id, expires_at) VALUES (?, ?, ?)")
                .param(sha256(token))
                .param(userId.toString())
                .param(toTimestamp(expiresAt))
                .update();
        return token;
    }

    public Optional<UUID> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256(token);
        Optional<StoredToken> stored = jdbc.sql("SELECT user_id, expires_at FROM auth_tokens WHERE token_hash = ?")
                .param(hash)
                .query(TokenService::map)
                .optional();
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        if (!stored.get().expiresAt().isAfter(Instant.now())) {
            jdbc.sql("DELETE FROM auth_tokens WHERE token_hash = ?").param(hash).update();
            return Optional.empty();
        }
        return Optional.of(stored.get().userId());
    }

    public void revoke(UUID userId, String token) {
        jdbc.sql("DELETE FROM auth_tokens WHERE token_hash = ? AND user_id = ?")
                .param(sha256(token))
                .param(userId.toString())
                .update();
    }

    public static String sha256(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static StoredToken map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new StoredToken(
                UUID.fromString(resultSet.getString("user_id")),
                SqlTimes.from(resultSet, "expires_at"));
    }

    private record StoredToken(UUID userId, Instant expiresAt) {}
}
