package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.AuthResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.AuthService;
import app.doublepan.server.web.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(MysqlConfigured.class)
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/api/auth/register")
    public ResponseEntity<AuthResponse> register(@RequestBody JsonNode body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(auth.register(body));
    }

    @PostMapping("/api/auth/login")
    public AuthResponse login(@RequestBody JsonNode body) {
        return auth.login(body);
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        auth.logout(CurrentUser.require(request), CurrentUser.token(request));
        return ResponseEntity.noContent().build();
    }
}
