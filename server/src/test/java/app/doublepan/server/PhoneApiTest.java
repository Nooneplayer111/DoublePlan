package app.doublepan.server;

import static org.assertj.core.api.Assertions.assertThat;

import app.doublepan.server.auth.TokenService;
import app.doublepan.server.web.RequestSizeFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(RequiresMysqlCondition.class)
class PhoneApiTest {

    private static final MysqlTestServer MYSQL = MysqlTestServer.isAvailable() ? MysqlTestServer.start() : null;
    private static final Path FILES =
            Path.of(System.getProperty("java.io.tmpdir"), "doublepan-files-" + UUID.randomUUID());

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        if (MYSQL == null) {
            throw new IllegalStateException(MysqlTestServer.SKIP_MESSAGE);
        }
        registry.add("doublepan.mysql.url", MYSQL::jdbcUrl);
        registry.add("doublepan.mysql.username", MYSQL::username);
        registry.add("doublepan.mysql.password", MYSQL::password);
        registry.add("doublepan.bcrypt-strength", () -> "4");
        registry.add("doublepan.files.dir", () -> FILES.toString());
    }

    @AfterAll
    static void stopMysql() throws Exception {
        if (MYSQL != null) {
            MYSQL.close();
        }
        if (Files.exists(FILES)) {
            try (var walk = Files.walk(FILES)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception exception) {
                        throw new IllegalStateException(exception);
                    }
                });
            }
        }
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    @Test
    void usesALocalDatabaseAndCapsThePool() {
        assertThat(MYSQL.jdbcUrl().contains("127.0.0.1") || MYSQL.jdbcUrl().contains("localhost"))
                .isTrue();
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        assertThat(((HikariDataSource) dataSource).getMaximumPoolSize()).isEqualTo(5);
        Long blobs = jdbc.sql(
                        """
                        SELECT COUNT(*) FROM information_schema.columns
                        WHERE table_schema = DATABASE()
                          AND LOWER(data_type) IN ('blob', 'tinyblob', 'mediumblob', 'longblob')
                        """)
                .query(Long.class)
                .single();
        assertThat(blobs).isZero();
    }

    @Test
    void healthStaysUpWhenMysqlIsConfigured() {
        ResponseEntity<String> response = rest.getForEntity("/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void registerLoginAndLogoutStoreOnlyHashes() throws Exception {
        String username = "user-" + UUID.randomUUID();
        ResponseEntity<String> registered = rest.postForEntity(
                "/api/auth/register", Map.of("username", username, "password", "password-1"), String.class);
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode created = json.readTree(registered.getBody());
        String token = created.get("token").asText();
        String userId = created.get("userId").asText();

        String passwordHash = jdbc.sql("SELECT password_hash FROM users WHERE id = ?")
                .param(userId)
                .query(String.class)
                .single();
        assertThat(passwordHash).startsWith("$2");
        assertThat(passwordHash).doesNotContain("password-1");

        String tokenHash = jdbc.sql("SELECT token_hash FROM auth_tokens WHERE user_id = ?")
                .param(userId)
                .query(String.class)
                .single();
        assertThat(tokenHash).isEqualTo(TokenService.sha256(token));
        assertThat(tokenHash).isNotEqualTo(token);
        Long plaintext = jdbc.sql("SELECT COUNT(*) FROM auth_tokens WHERE token_hash = ?")
                .param(token)
                .query(Long.class)
                .single();
        assertThat(plaintext).isZero();

        ResponseEntity<String> loggedIn = rest.postForEntity(
                "/api/auth/login", Map.of("username", username, "password", "password-1"), String.class);
        assertThat(loggedIn.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(json.readTree(loggedIn.getBody()).get("token").asText()).isNotBlank();

        ResponseEntity<String> wrongPassword = rest.postForEntity(
                "/api/auth/login", Map.of("username", username, "password", "not-the-password"), String.class);
        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> duplicate = rest.postForEntity(
                "/api/auth/register", Map.of("username", username, "password", "password-1"), String.class);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<String> logout = send(HttpMethod.POST, "/api/auth/logout", token, null);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        ResponseEntity<String> afterLogout = send(HttpMethod.GET, "/api/sync", token, null);
        assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void syncsTodosAndMomentMetadataForTheSignedInUser() throws Exception {
        Auth owner = register();
        Auth other = register();
        assertThat(send(HttpMethod.GET, "/api/sync", null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        UUID deviceId = UUID.randomUUID();
        ResponseEntity<String> device = send(
                HttpMethod.POST,
                "/api/devices",
                owner.token(),
                Map.of("id", deviceId.toString(), "displayName", "Pixel", "platform", "android"));
        assertThat(device.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(send(
                                HttpMethod.POST,
                                "/api/devices",
                                owner.token(),
                                Map.of("id", UUID.randomUUID().toString(), "displayName", "iPhone", "platform", "ios"))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        Instant earlier = Instant.parse("2026-01-01T00:00:00Z");
        Instant later = Instant.parse("2026-01-02T00:00:00Z");
        UUID firstTodo = UUID.randomUUID();
        UUID secondTodo = UUID.randomUUID();
        assertThat(send(
                                HttpMethod.POST,
                                "/api/todos",
                                owner.token(),
                                Map.of(
                                        "id",
                                        firstTodo.toString(),
                                        "title",
                                        "Buy milk",
                                        "note",
                                        "oat",
                                        "dueAt",
                                        "2026-01-03T00:00:00Z",
                                        "remindAt",
                                        "2026-01-03T00:05:00Z",
                                        "updatedAt",
                                        earlier.toString()))
                        .getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(send(
                                HttpMethod.POST,
                                "/api/todos",
                                owner.token(),
                                Map.of("id", secondTodo.toString(), "title", "Walk", "updatedAt", later.toString()))
                        .getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(send(
                                HttpMethod.PATCH,
                                "/api/todos/" + secondTodo,
                                owner.token(),
                                Map.of("updatedAt", earlier.toString(), "title", "Stale"))
                        .getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        UUID momentId = UUID.randomUUID();
        UUID assetId = UUID.randomUUID();
        ResponseEntity<String> moment = send(
                HttpMethod.POST,
                "/api/moments",
                owner.token(),
                Map.of(
                        "id",
                        momentId.toString(),
                        "deviceId",
                        deviceId.toString(),
                        "body",
                        "Morning light",
                        "takenAt",
                        "2026-01-01T08:00:00Z",
                        "updatedAt",
                        later.toString(),
                        "diskPath",
                        "/tmp/should-not-stick",
                        "assets",
                        java.util.List.of(Map.of(
                                "id",
                                assetId.toString(),
                                "clientAssetId",
                                "local-1",
                                "mime",
                                "image/jpeg",
                                "byteSize",
                                2048))));
        assertThat(moment.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode createdMoment = json.readTree(moment.getBody());
        assertThat(createdMoment.get("assets")).hasSize(1);
        assertThat(createdMoment.get("assets").get(0).has("diskPath")).isFalse();
        assertThat(createdMoment.toString()).doesNotContain("/tmp/should-not-stick");

        Long storedPaths = jdbc.sql(
                        "SELECT COUNT(*) FROM moment_assets WHERE id = ? AND disk_path IS NOT NULL")
                .param(assetId.toString())
                .query(Long.class)
                .single();
        assertThat(storedPaths).isZero();

        ResponseEntity<String> rejectedBytes = send(
                HttpMethod.POST,
                "/api/moments",
                owner.token(),
                Map.of(
                        "id",
                        UUID.randomUUID().toString(),
                        "deviceId",
                        deviceId.toString(),
                        "body",
                        "nope",
                        "takenAt",
                        later.toString(),
                        "assets",
                        java.util.List.of(Map.of(
                                "id",
                                UUID.randomUUID().toString(),
                                "clientAssetId",
                                "local-2",
                                "mime",
                                "image/jpeg",
                                "byteSize",
                                10,
                                "bytes",
                                "AAAA"))));
        assertThat(rejectedBytes.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        JsonNode full = json.readTree(sync(owner.token(), null).getBody());
        assertThat(full.get("todos")).hasSize(2);
        assertThat(full.get("moments")).hasSize(1);
        assertThat(full.get("moments").get(0).get("body").asText()).isEqualTo("Morning light");
        assertThat(full.get("moments").get(0).get("assets").get(0).get("byteSize").asLong()).isEqualTo(2048);

        JsonNode incremental = json.readTree(sync(owner.token(), earlier).getBody());
        assertThat(ids(incremental.get("todos"))).containsExactly(secondTodo.toString());
        assertThat(incremental.get("moments")).hasSize(1);

        assertThat(send(
                                HttpMethod.PATCH,
                                "/api/todos/" + firstTodo,
                                owner.token(),
                                Map.of("completedAt", "2026-01-04T00:00:00Z", "updatedAt", "2026-01-01T03:00:00Z"))
                        .getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(send(HttpMethod.DELETE, "/api/todos/" + secondTodo, owner.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(send(HttpMethod.DELETE, "/api/moments/" + momentId, owner.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);

        JsonNode afterDelete = json.readTree(sync(owner.token(), null).getBody());
        assertThat(ids(afterDelete.get("todos"))).containsExactly(firstTodo.toString());
        assertThat(afterDelete.get("moments")).isEmpty();

        JsonNode tombstones = json.readTree(sync(owner.token(), later).getBody());
        assertThat(ids(tombstones.get("todos"))).containsExactly(secondTodo.toString());
        assertThat(tombstones.get("todos").get(0).get("deletedAt").isNull()).isFalse();
        assertThat(tombstones.get("moments")).hasSize(1);
        assertThat(tombstones.get("moments").get(0).get("deletedAt").isNull()).isFalse();

        JsonNode otherSync = json.readTree(send(HttpMethod.GET, "/api/sync", other.token(), null).getBody());
        assertThat(otherSync.get("todos")).isEmpty();
        assertThat(otherSync.get("moments")).isEmpty();
        assertThat(send(HttpMethod.PATCH, "/api/todos/" + firstTodo, other.token(), Map.of("title", "stolen"))
                        .getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void rejectsBodiesOver256KbAndMultipart() {
        Auth auth = register();
        byte[] body = new byte[RequestSizeFilter.MAX_BYTES + 1];
        Arrays.fill(body, (byte) '{');
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(auth.token());
        ResponseEntity<String> oversized =
                rest.exchange("/api/todos", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        assertThat(oversized.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);

        HttpHeaders multipart = new HttpHeaders();
        multipart.setContentType(MediaType.MULTIPART_FORM_DATA);
        multipart.setBearerAuth(auth.token());
        ResponseEntity<String> upload =
                rest.exchange("/api/moments", HttpMethod.POST, new HttpEntity<>("file-bytes", multipart), String.class);
        assertThat(upload.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }

    @Test
    void photoUploadStreamsToDiskAndStaysOnTheAccount() throws Exception {
        Auth owner = register();
        Auth other = register();
        UUID deviceId = UUID.randomUUID();
        assertThat(send(
                                HttpMethod.POST,
                                "/api/devices",
                                owner.token(),
                                Map.of("id", deviceId.toString(), "displayName", "Pixel", "platform", "android"))
                        .getStatusCode())
                .isEqualTo(HttpStatus.OK);

        byte[] photo = "jpeg-bytes".getBytes(StandardCharsets.UTF_8);
        ResponseEntity<String> uploaded = upload(owner.token(), deviceId, "shot.jpg", photo);
        assertThat(uploaded.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode created = json.readTree(uploaded.getBody());
        String transferId = created.get("id").asText();
        assertThat(created.get("originalName").asText()).isEqualTo("shot.jpg");
        assertThat(created.get("byteSize").asLong()).isEqualTo(photo.length);
        assertThat(created.toString()).doesNotContain("diskPath");

        String diskPath = jdbc.sql("SELECT disk_path FROM transfers WHERE id = ?")
                .param(transferId)
                .query(String.class)
                .single();
        assertThat(diskPath).doesNotContain("/");
        assertThat(diskPath).doesNotContain("shot");
        byte[] stored = Files.readAllBytes(FILES.resolve(diskPath));
        assertThat(stored).isEqualTo(photo);

        JsonNode listed = json.readTree(send(HttpMethod.GET, "/api/transfers", owner.token(), null).getBody());
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).get("id").asText()).isEqualTo(transferId);
        assertThat(json.readTree(send(HttpMethod.GET, "/api/transfers", other.token(), null).getBody()))
                .isEmpty();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(owner.token());
        ResponseEntity<byte[]> downloaded = rest.exchange(
                "/api/transfers/" + transferId + "/content",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                byte[].class);
        assertThat(downloaded.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(downloaded.getBody()).isEqualTo(photo);
        headers.setBearerAuth(other.token());
        assertThat(rest.exchange(
                                "/api/transfers/" + transferId + "/content",
                                HttpMethod.GET,
                                new HttpEntity<>(headers),
                                String.class)
                        .getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        UUID momentId = UUID.randomUUID();
        UUID assetId = UUID.randomUUID();
        ResponseEntity<String> moment = send(
                HttpMethod.POST,
                "/api/moments",
                owner.token(),
                Map.of(
                        "id",
                        momentId.toString(),
                        "deviceId",
                        deviceId.toString(),
                        "body",
                        "uploaded",
                        "takenAt",
                        "2026-02-01T00:00:00Z",
                        "assets",
                        java.util.List.of(Map.of(
                                "id",
                                assetId.toString(),
                                "clientAssetId",
                                "up-1",
                                "mime",
                                "image/jpeg",
                                "byteSize",
                                photo.length,
                                "transferId",
                                transferId))));
        assertThat(moment.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode asset = json.readTree(moment.getBody()).get("assets").get(0);
        assertThat(asset.get("transferId").asText()).isEqualTo(transferId);
        assertThat(asset.has("diskPath")).isFalse();
        String assetPath = jdbc.sql("SELECT disk_path FROM moment_assets WHERE id = ?")
                .param(assetId.toString())
                .query(String.class)
                .single();
        assertThat(assetPath).isEqualTo(diskPath);

        assertThat(send(HttpMethod.DELETE, "/api/transfers/" + transferId, owner.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(json.readTree(send(HttpMethod.GET, "/api/transfers", owner.token(), null).getBody()))
                .isEmpty();
        assertThat(Files.exists(FILES.resolve(diskPath))).isFalse();
        Long leftoverPaths = jdbc.sql(
                        "SELECT COUNT(*) FROM moment_assets WHERE id = ? AND disk_path IS NOT NULL")
                .param(assetId.toString())
                .query(Long.class)
                .single();
        assertThat(leftoverPaths).isZero();
    }

    @Test
    void photoDirectoryCapRejectsAnotherUpload() throws Exception {
        Auth owner = register();
        UUID deviceId = UUID.randomUUID();
        send(HttpMethod.POST, "/api/devices", owner.token(), Map.of(
                "id", deviceId.toString(), "displayName", "Pixel", "platform", "android"));
        Files.createDirectories(FILES);
        Path pad = FILES.resolve("pad");
        try (var channel = java.nio.channels.FileChannel.open(
                pad, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)) {
            channel.position(app.doublepan.server.service.FileStore.MAX_DIRECTORY_BYTES - 1);
            channel.write(java.nio.ByteBuffer.wrap(new byte[] {0}));
        }
        ResponseEntity<String> rejected = upload(owner.token(), deviceId, "more.jpg", new byte[] {1, 2, 3});
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(rejected.getBody()).contains("1GB");
        Files.deleteIfExists(pad);
    }

    private ResponseEntity<String> upload(String token, UUID deviceId, String filename, byte[] photo) {
        String boundary = "doublepanbound";
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"deviceId\"\r\n\r\n"
                + deviceId + "\r\n--"
                + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n"
                + new String(photo, StandardCharsets.UTF_8)
                + "\r\n--" + boundary + "--\r\n";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("multipart/form-data; boundary=" + boundary));
        headers.setBearerAuth(token);
        return rest.exchange(
                "/api/transfers", HttpMethod.POST, new HttpEntity<>(body.getBytes(StandardCharsets.UTF_8), headers), String.class);
    }

    private Auth register() {
        String username = "user-" + UUID.randomUUID();
        ResponseEntity<String> response = rest.postForEntity(
                "/api/auth/register", Map.of("username", username, "password", "password-1"), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        try {
            JsonNode node = json.readTree(response.getBody());
            return new Auth(node.get("token").asText());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private ResponseEntity<String> send(HttpMethod method, String path, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private ResponseEntity<String> sync(String token, Instant since) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);
        if (since == null) {
            return rest.exchange("/api/sync", HttpMethod.GET, entity, String.class);
        }
        return rest.exchange("/api/sync?since={since}", HttpMethod.GET, entity, String.class, since.toString());
    }

    private static java.util.List<String> ids(JsonNode array) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        array.forEach(node -> ids.add(node.get("id").asText()));
        return ids;
    }

    private record Auth(String token) {}
}
