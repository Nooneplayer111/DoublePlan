package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.SyncResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.SyncService;
import app.doublepan.server.web.ApiException;
import app.doublepan.server.web.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.springframework.context.annotation.Conditional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(MysqlConfigured.class)
public class SyncController {

    private final SyncService sync;

    public SyncController(SyncService sync) {
        this.sync = sync;
    }

    @GetMapping("/api/sync")
    public SyncResponse sync(HttpServletRequest request, @RequestParam(required = false) String since) {
        return sync.sync(CurrentUser.require(request), parseSince(since));
    }

    private static Instant parseSince(String since) {
        if (since == null || since.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(since);
        } catch (DateTimeParseException exception) {
            throw ApiException.badRequest("since must be an ISO-8601 UTC instant.");
        }
    }
}
