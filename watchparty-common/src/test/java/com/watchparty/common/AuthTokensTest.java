package com.watchparty.common;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AuthTokensTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final AuthTokens tokens = new AuthTokens("secret", Duration.ofHours(1), clock);
    private final AuthUser alice = new AuthUser("u1", "9000000001", "Alice");

    @Test
    void roundTrips() {
        assertThat(tokens.verify(tokens.issue(alice))).contains(alice);
        assertThat(tokens.verify("Bearer " + tokens.issue(alice))).contains(alice);
    }

    @Test
    void rejectsTamperedOrForeignTokens() {
        String token = tokens.issue(alice);
        String tampered = "x" + token.substring(1);
        assertThat(tokens.verify(tampered)).isEmpty();
        assertThat(new AuthTokens("other", Duration.ofHours(1), clock).verify(token)).isEmpty();
        assertThat(tokens.verify("garbage")).isEmpty();
        assertThat(tokens.verify(null)).isEmpty();
    }

    @Test
    void rejectsExpiredTokens() {
        String token = tokens.issue(alice);
        Clock later = Clock.offset(clock, Duration.ofHours(2));
        assertThat(new AuthTokens("secret", Duration.ofHours(1), later).verify(token)).isEmpty();
    }
}
