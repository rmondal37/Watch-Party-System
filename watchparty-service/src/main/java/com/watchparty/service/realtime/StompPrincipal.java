package com.watchparty.service.realtime;

import com.watchparty.common.AuthUser;

import java.security.Principal;

/** The authenticated user of a WebSocket session, plus the device it connected from. */
public record StompPrincipal(AuthUser user, String deviceId) implements Principal {
    @Override
    public String getName() {
        return user.userId();
    }
}
