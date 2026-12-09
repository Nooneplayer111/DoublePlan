package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.TransferResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.TransferService;
import app.doublepan.server.web.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(MysqlConfigured.class)
public class TransferController {

    private final TransferService transfers;

    public TransferController(TransferService transfers) {
        this.transfers = transfers;
    }

    @PostMapping(value = "/api/transfers", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TransferResponse> upload(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(transfers.store(CurrentUser.require(request), request));
    }

    @GetMapping("/api/transfers")
    public List<TransferResponse> list(HttpServletRequest request) {
        return transfers.list(CurrentUser.require(request));
    }

    @GetMapping("/api/transfers/{id}/content")
    public void content(HttpServletRequest request, HttpServletResponse response, @PathVariable UUID id)
            throws IOException {
        transfers.writeContent(CurrentUser.require(request), id, response);
    }

    @DeleteMapping("/api/transfers/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable UUID id) {
        transfers.delete(CurrentUser.require(request), id);
        return ResponseEntity.noContent().build();
    }
}
