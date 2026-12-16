package com.watchparty.service.service;

import com.watchparty.common.AuthUser;
import com.watchparty.common.ChatEvent;
import com.watchparty.common.ChatEventType;
import com.watchparty.service.api.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/** Chat and emoji reactions. Ephemeral: validated and fanned out through Kafka, never stored. */
@Service
public class ChatService {
    public static final int MAX_LENGTH = 500;
    public static final Set<String> EMOJIS = Set.of("😂", "❤️", "🔥", "👏", "😮", "😢", "🎉", "👍");

    private final PresenceService presence;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final RateLimiter chatLimiter;
    private final RateLimiter reactionLimiter;

    public ChatService(PresenceService presence, ApplicationEventPublisher events, Clock clock) {
        this.presence = presence;
        this.events = events;
        this.clock = clock;
        this.chatLimiter = new RateLimiter(5, Duration.ofSeconds(5), clock);
        this.reactionLimiter = new RateLimiter(10, Duration.ofSeconds(5), clock);
    }

    public void chat(UUID partyId, AuthUser user, String sessionId, String rawText) {
        requireJoined(partyId, sessionId);
        String text = rawText == null ? "" : rawText.strip();
        if (text.isEmpty()) {
            throw ApiException.badRequest("EMPTY_MESSAGE", "Message is empty");
        }
        if (text.length() > MAX_LENGTH) {
            throw ApiException.badRequest("MESSAGE_TOO_LONG", "Messages can be at most " + MAX_LENGTH + " characters");
        }
        if (!chatLimiter.tryAcquire(user.userId())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Slow down a little");
        }
        events.publishEvent(new ChatEvent(ChatEventType.CHAT, UUID.randomUUID().toString(), partyId.toString(),
                user.userId(), user.name(), text, null, null, clock.millis()));
    }

    public void react(UUID partyId, AuthUser user, String sessionId, String emoji) {
        requireJoined(partyId, sessionId);
        if (emoji == null || !EMOJIS.contains(emoji)) {
            throw ApiException.badRequest("INVALID_EMOJI", "Unsupported reaction");
        }
        if (!reactionLimiter.tryAcquire(user.userId())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Slow down a little");
        }
        events.publishEvent(new ChatEvent(ChatEventType.REACTION, UUID.randomUUID().toString(), partyId.toString(),
                user.userId(), user.name(), null, emoji, null, clock.millis()));
    }

    private void requireJoined(UUID partyId, String sessionId) {
        if (!presence.isJoined(sessionId, partyId)) {
            throw ApiException.forbidden("NOT_JOINED", "Join the watch party first");
        }
    }
}
