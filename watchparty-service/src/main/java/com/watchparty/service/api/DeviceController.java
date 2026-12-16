package com.watchparty.service.api;

import com.watchparty.common.AuthUser;
import com.watchparty.service.service.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {
    private final AuthService auth;

    public DeviceController(AuthService auth) {
        this.auth = auth;
    }

    public record RegisterDeviceRequest(String deviceId) {
    }

    @PostMapping
    public ResponseEntity<Void> register(AuthUser user, @RequestBody RegisterDeviceRequest req) {
        auth.registerDevice(user, req.deviceId());
        return ResponseEntity.noContent().build();
    }
}
