package com.watchparty.service.api;

import com.watchparty.common.AuthUser;
import com.watchparty.service.service.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    public record LoginRequest(String phoneNumber, String name) {
    }

    /** Mock login: phone number (+ name for a new user), no OTP. */
    @PostMapping("/login")
    public AuthService.LoginResponse login(@RequestBody LoginRequest req) {
        return auth.login(req.phoneNumber(), req.name());
    }

    @GetMapping("/me")
    public AuthService.UserDto me(AuthUser user) {
        return auth.me(user);
    }
}
