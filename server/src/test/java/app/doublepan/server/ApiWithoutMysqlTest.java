package app.doublepan.server;

import static org.assertj.core.api.Assertions.assertThat;

import app.doublepan.server.web.DatabaseGateFilter;
import app.doublepan.server.web.RequestSizeFilter;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiWithoutMysqlTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void healthDoesNotNeedMysql() {
        ResponseEntity<String> response = rest.getForEntity("/health", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void apiReportsThatMysqlIsNotConfigured() {
        ResponseEntity<String> response = rest.postForEntity(
                "/api/auth/register",
                Map.of("username", "offline", "password", "password-1"),
                String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).contains("database_unavailable");
        assertThat(response.getBody()).contains(DatabaseGateFilter.MESSAGE);
        assertThat(response.getBody()).doesNotContain("root");
    }

    @Test
    void oversizedBodyIsRejectedBeforeTheDatabase() {
        byte[] body = new byte[RequestSizeFilter.MAX_BYTES + 1];
        Arrays.fill(body, (byte) 'x');
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response =
                rest.exchange("/api/auth/register", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody()).contains("payload_too_large");
    }

    @Test
    void multipartUploadIsRejected() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<String> response =
                rest.exchange("/api/moments", HttpMethod.POST, new HttpEntity<>("not-a-file", headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody()).contains("unsupported_media_type");
    }

    @Test
    void photoUploadWithoutMysqlStillBoots() {
        ResponseEntity<String> health = rest.getForEntity("/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("multipart/form-data; boundary=bound"));
        ResponseEntity<String> upload = rest.exchange(
                "/api/transfers",
                HttpMethod.POST,
                new HttpEntity<>("--bound--\r\n", headers),
                String.class);
        assertThat(upload.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(upload.getBody()).contains("database_unavailable");
    }
}
