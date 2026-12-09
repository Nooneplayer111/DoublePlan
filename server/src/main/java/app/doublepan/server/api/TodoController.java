package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.TodoResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.TodoService;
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
public class TodoController {

    private final TodoService todos;

    public TodoController(TodoService todos) {
        this.todos = todos;
    }

    @PostMapping("/api/todos")
    public ResponseEntity<TodoResponse> create(HttpServletRequest request, @RequestBody JsonNode body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(todos.create(CurrentUser.require(request), body));
    }

    @PatchMapping("/api/todos/{id}")
    public TodoResponse update(HttpServletRequest request, @PathVariable UUID id, @RequestBody JsonNode body) {
        return todos.update(CurrentUser.require(request), id, body);
    }

    @DeleteMapping("/api/todos/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable UUID id) {
        todos.delete(CurrentUser.require(request), id);
        return ResponseEntity.noContent().build();
    }
}
