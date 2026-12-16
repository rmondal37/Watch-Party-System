package com.watchparty.service.realtime;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.AuthUser;
import com.watchparty.common.PartyStatus;
import com.watchparty.service.domain.WatchParty;
import com.watchparty.service.repo.DeviceRepository;
import com.watchparty.service.repo.WatchPartyRepository;
import com.watchparty.service.service.AccessService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side authorisation for the WebSocket:
 * <ul>
 *   <li>CONNECT needs a valid token ({@code Authorization} header) and a {@code deviceId} header naming a
 *   device registered to that user ({@code devices} table);</li>
 *   <li>SUBSCRIBE to a party topic needs the allowList (or being the creator) and a party that has not ended;</li>
 *   <li>only the known destinations can be subscribed to.</li>
 * </ul>
 * A thrown exception becomes a STOMP ERROR frame and the client is disconnected.
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {
    private static final Pattern PARTY_TOPIC = Pattern.compile("^/topic/party\\.([0-9a-fA-F-]{36})$");
    private static final Pattern USER_QUEUE = Pattern.compile("^/user/queue/(party|errors|pong)$");
    private static final Pattern DEVICE_ID = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

    private final AuthTokens tokens;
    private final WatchPartyRepository parties;
    private final AccessService access;
    private final SessionRegistry sessions;
    private final DeviceRepository devices;

    public StompAuthInterceptor(AuthTokens tokens, WatchPartyRepository parties, AccessService access,
                                SessionRegistry sessions, DeviceRepository devices) {
        this.devices = devices;
        this.tokens = tokens;
        this.parties = parties;
        this.access = access;
        this.sessions = sessions;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            AuthUser user = tokens.verify(accessor.getFirstNativeHeader("Authorization"))
                    .orElseThrow(() -> new MessagingException("UNAUTHENTICATED: log in again"));
            String deviceId = accessor.getFirstNativeHeader("deviceId");
            if (deviceId == null || !DEVICE_ID.matcher(deviceId).matches()) {
                throw new MessagingException("INVALID_DEVICE: deviceId header is required");
            }
            // HLD Device entity: the device must have been registered (POST /api/devices) to this same user.
            UUID userId = UUID.fromString(user.userId());
            boolean registered = devices.findById(deviceId).map(d -> userId.equals(d.getUserId())).orElse(false);
            if (!registered) {
                throw new MessagingException("UNKNOWN_DEVICE: this device is not registered to your account");
            }
            accessor.setUser(new StompPrincipal(user, deviceId));
        } else if (command == StompCommand.SUBSCRIBE) {
            checkSubscribe(accessor);
        } else if (command == StompCommand.SEND && !(accessor.getUser() instanceof StompPrincipal)) {
            throw new MessagingException("UNAUTHENTICATED");
        }
        return message;
    }

    private void checkSubscribe(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof StompPrincipal principal)) {
            throw new MessagingException("UNAUTHENTICATED");
        }
        String destination = Optional.ofNullable(accessor.getDestination()).orElse("");
        if (USER_QUEUE.matcher(destination).matches()) {
            return;
        }
        Matcher m = PARTY_TOPIC.matcher(destination);
        if (!m.matches()) {
            throw new MessagingException("FORBIDDEN: unknown destination " + destination);
        }
        WatchParty party = parties.findById(UUID.fromString(m.group(1)))
                .orElseThrow(() -> new MessagingException("PARTY_NOT_FOUND"));
        if (!access.canAccess(party, principal.user())) {
            throw new MessagingException("NOT_INVITED: your phone number is not on the invite list");
        }
        if (party.getStatus() == PartyStatus.ENDED) {
            throw new MessagingException("PARTY_ENDED");
        }
        sessions.subscribed(accessor.getSessionId(), party.getId(), principal.user());
    }
}
