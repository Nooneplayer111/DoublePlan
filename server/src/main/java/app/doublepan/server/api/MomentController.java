package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.MomentResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.MomentService;
import app.doublepan.server.web.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(MysqlConfigured.class)
public class MomentController {

    private final MomentService moments;

    public MomentController(MomentService moments) {
        this.moments = moments;
    }

    @PostMapping("/api/moments")
    public ResponseEntity<MomentResponse> create(HttpServletRequest request, @RequestBody JsonNode body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(moments.create(CurrentUser.require(request), body));
    }

    @PatchMapping("/api/moments/{id}")
    public MomentResponse update(HttpServletRequest request, @PathVariable UUID id, @RequestBody JsonNode body) {
        return moments.update(CurrentUser.require(request), id, body);
    }

    @DeleteMapping("/api/moments/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable UUID id) {
        moments.delete(CurrentUser.require(request), id);
        return ResponseEntity.noContent().build();
    }
}
