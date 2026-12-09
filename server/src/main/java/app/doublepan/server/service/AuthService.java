package app.doublepan.server.service;

import static app.doublepan.server.db.SqlTimes.toTimestamp;

import app.doublepan.server.api.ApiTypes.AuthResponse;
import app.doublepan.server.auth.PasswordHasher;
import app.doublepan.server.auth.TokenService;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class AuthService {

    private final JdbcClient jdbc;
    private final PasswordHasher hasher;
    private final TokenService tokens;
    private final String dummyHash;

    public AuthService(JdbcClient jdbc, PasswordHasher hasher, TokenService tokens) {
        this.jdbc = jdbc;
        this.hasher = hasher;
        this.tokens = tokens;
        this.dummyHash = hasher.hash("not-a-real-password");
    }

    @Transactional
    public AuthResponse register(JsonNode body) {
        Jsons.requireObject(body);
        String username = Jsons.username(body);
        String password = Jsons.password(body);
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)")
                    .param(id.toString())
                    .param(username)
                    .param(hasher.hash(password))
                    .param(toTimestamp(Instant.now()))
                    .update();
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("That username is already registered.");
        }
        return new AuthResponse(id, tokens.issue(id));
    }

    @Transactional
    public AuthResponse login(JsonNode body) {
        Jsons.requireObject(body);
        String username = Jsons.username(body);
        String password = Jsons.password(body);
        Optional<UserRow> user = findByUsername(username);
        if (user.isEmpty()) {
            hasher.matches(password, dummyHash);
            throw ApiException.unauthorized("Invalid username or password.");
        }
        if (!hasher.matches(password, user.get().passwordHash())) {
            throw ApiException.unauthorized("Invalid username or password.");
        }
        return new AuthResponse(user.get().id(), tokens.issue(user.get().id()));
    }

    @Transactional
    public void logout(UUID userId, String token) {
        tokens.revoke(userId, token);
    }

    private Optional<UserRow> findByUsername(String username) {
        return jdbc.sql("SELECT id, password_hash FROM users WHERE username = ?")
                .param(username)
                .query(AuthService::map)
                .optional();
    }

    private static UserRow map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new UserRow(UUID.fromString(resultSet.getString("id")), resultSet.getString("password_hash"));
    }

    private record UserRow(UUID id, String passwordHash) {}
}
