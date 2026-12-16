package com.watchparty.service.service;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.AuthUser;
import com.watchparty.service.api.ApiException;
import com.watchparty.service.domain.Device;
import com.watchparty.service.domain.User;
import com.watchparty.service.repo.DeviceRepository;
import com.watchparty.service.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/** Mock phone login (no OTP): stands in for the platform's real authentication. */
@Service
public class AuthService {
    private final UserRepository users;
    private final DeviceRepository devices;
    private final AuthTokens tokens;
    private final Clock clock;

    public AuthService(UserRepository users, DeviceRepository devices, AuthTokens tokens, Clock clock) {
        this.users = users;
        this.devices = devices;
        this.tokens = tokens;
        this.clock = clock;
    }

    public record UserDto(String id, String phoneNumber, String name) {
    }

    public record LoginResponse(String token, UserDto user) {
    }

    @Transactional
    public LoginResponse login(String rawPhone, String rawName) {
        String phone = PhoneNumbers.normalize(rawPhone)
                .orElseThrow(() -> ApiException.badRequest("INVALID_PHONE", "Enter a valid 10-digit phone number"));
        String name = rawName == null ? "" : rawName.trim();
        if (name.length() > 100) {
            throw ApiException.badRequest("INVALID_NAME", "Name is too long");
        }
        User user = users.findByPhoneNumber(phone).orElse(null);
        if (user == null) {
            if (name.isEmpty()) {
                throw ApiException.badRequest("NAME_REQUIRED", "Enter your name to create an account");
            }
            user = users.save(new User(UUID.randomUUID(), phone, name, clock.instant()));
        } else if (!name.isEmpty() && !name.equals(user.getName())) {
            user.setName(name);
        }
        AuthUser authUser = new AuthUser(user.getId().toString(), user.getPhoneNumber(), user.getName());
        return new LoginResponse(tokens.issue(authUser), toDto(user));
    }

    @Transactional(readOnly = true)
    public UserDto me(AuthUser authUser) {
        return users.findById(UUID.fromString(authUser.userId()))
                .map(AuthService::toDto)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
                        "UNAUTHENTICATED", "User no longer exists"));
    }

    /** HLD Device entity: remembers which devices a user is logged in on. */
    @Transactional
    public void registerDevice(AuthUser authUser, String deviceId) {
        if (deviceId == null || !deviceId.matches("[A-Za-z0-9-]{8,64}")) {
            throw ApiException.badRequest("INVALID_DEVICE", "deviceId must be 8-64 letters, digits or dashes");
        }
        UUID userId = UUID.fromString(authUser.userId());
        Device device = devices.findById(deviceId).orElse(null);
        if (device == null) {
            devices.save(new Device(deviceId, userId, clock.instant()));
        } else {
            device.setUserId(userId);
            device.setLastSeenAt(clock.instant());
        }
    }

    private static UserDto toDto(User u) {
        return new UserDto(u.getId().toString(), u.getPhoneNumber(), u.getName());
    }
}
