package app.doublepan.server.api;

import app.doublepan.server.api.ApiTypes.DeviceResponse;
import app.doublepan.server.config.MysqlConfigured;
import app.doublepan.server.service.DeviceService;
import app.doublepan.server.web.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Conditional(MysqlConfigured.class)
public class DeviceController {

    private final DeviceService devices;

    public DeviceController(DeviceService devices) {
        this.devices = devices;
    }

    @PostMapping("/api/devices")
    public DeviceResponse register(HttpServletRequest request, @RequestBody JsonNode body) {
        return devices.register(CurrentUser.require(request), body);
    }
}
