package com.watchparty.streaming;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.AuthUser;
import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.PlaybackState;
import com.watchparty.common.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * HLD arrow "Streaming Platform -> Kafka elapsed_timestamp": the host's player reports its position
 * every few seconds; we stamp it with the server time and publish it keyed by watchPartyId.
 * WatchParty Service decides whether to apply it (only the host's, only for the current state version).
 */
@RestController
@RequestMapping("/api/stream")
public class HeartbeatController {
    private static final Logger log = LoggerFactory.getLogger(HeartbeatController.class);

    private final KafkaTemplate<String, String> kafka;
    private final AuthTokens tokens;
    private final Clock clock;

    public HeartbeatController(KafkaTemplate<String, String> kafka, AuthTokens tokens, Clock clock) {
        this.kafka = kafka;
        this.tokens = tokens;
        this.clock = clock;
    }

    public record HeartbeatRequest(String watchPartyId, Long positionMs, PlaybackState playbackState,
                                   Long stateVersion) {
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<Map<String, String>> heartbeat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody HeartbeatRequest req) {
        Optional<AuthUser> user = tokens.verify(authorization);
        if (user.isEmpty()) {
            return error(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Please log in");
        }
        if (!isUuid(req.watchPartyId()) || req.positionMs() == null || req.positionMs() < 0
                || req.playbackState() == null || req.stateVersion() == null || req.stateVersion() < 0) {
            return error(HttpStatus.BAD_REQUEST, "INVALID_HEARTBEAT",
                    "watchPartyId, positionMs, playbackState and stateVersion are required");
        }
        PartyEvent event = PartyEvent.heartbeat(req.watchPartyId(), req.positionMs(), req.playbackState(),
                req.stateVersion(), clock.millis(), user.get().userId());
        try {
            kafka.send(Topics.ELAPSED_TIMESTAMP, req.watchPartyId(), Json.write(event)).get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Could not publish heartbeat: {}", e.getMessage());
            return error(HttpStatus.SERVICE_UNAVAILABLE, "KAFKA_UNAVAILABLE", "Heartbeat not recorded");
        }
        return ResponseEntity.accepted().build();
    }

    private static boolean isUuid(String s) {
        try {
            UUID.fromString(s);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("code", code, "message", message));
    }
}
