package com.watchparty.common;

import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Minimal signed token for the mock phone login: {@code base64url(payload).base64url(hmacSha256(payload))}.
 * Stands in for the platform's real auth; both WatchParty Service and Streaming Platform verify it
 * with the same shared secret.
 */
public final class AuthTokens {
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final byte[] secret;
    private final Duration ttl;
    private final Clock clock;

    public AuthTokens(String secret, Duration ttl, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("auth secret must not be blank");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttl = ttl;
        this.clock = clock;
    }

    public String issue(AuthUser user) {
        try {
            Map<String, Object> payload = Map.of(
                    "uid", user.userId(),
                    "phone", user.phoneNumber(),
                    "name", user.name(),
                    "exp", clock.millis() + ttl.toMillis());
            String body = ENC.encodeToString(JSON.writeValueAsBytes(payload));
            return body + "." + ENC.encodeToString(sign(body));
        } catch (Exception e) {
            throw new IllegalStateException("could not issue token", e);
        }
    }

    /** Returns the user if the token is well-formed, correctly signed and not expired. */
    public Optional<AuthUser> verify(String token) {
        if (token == null) {
            return Optional.empty();
        }
        String raw = token.startsWith("Bearer ") ? token.substring(7) : token;
        int dot = raw.indexOf('.');
        if (dot <= 0 || dot == raw.length() - 1) {
            return Optional.empty();
        }
        String body = raw.substring(0, dot);
        try {
            byte[] expected = sign(body);
            byte[] actual = DEC.decode(raw.substring(dot + 1));
            if (!MessageDigest.isEqual(expected, actual)) {
                return Optional.empty();
            }
            Map<?, ?> payload = JSON.readValue(DEC.decode(body), Map.class);
            long exp = ((Number) payload.get("exp")).longValue();
            if (exp < clock.millis()) {
                return Optional.empty();
            }
            return Optional.of(new AuthUser((String) payload.get("uid"), (String) payload.get("phone"),
                    (String) payload.get("name")));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
    }
}
