package app.doublepan.server.service;

import app.doublepan.server.api.ApiTypes.SyncResponse;
import app.doublepan.server.config.MysqlConfigured;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Conditional(MysqlConfigured.class)
@DependsOn("flyway")
public class SyncService {

    private final TodoService todos;
    private final MomentService moments;

    public SyncService(TodoService todos, MomentService moments) {
        this.todos = todos;
        this.moments = moments;
    }

    @Transactional(readOnly = true)
    public SyncResponse sync(UUID userId, Instant since) {
        return new SyncResponse(todos.changedSince(userId, since), moments.changedSince(userId, since));
    }
}
