package com.watchparty.service.realtime;

import com.watchparty.common.AuthUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * The WebSocket sessions that are really open on this pod, taken from the socket layer itself rather than
 * from STOMP events. Used to:
 * <ul>
 *   <li>refresh presence only for sessions that are still open (a row whose cleanup failed then goes stale);</li>
 *   <li>find this pod's subscribers of a party, so their access can be re-checked and revoked.</li>
 * </ul>
 * The STOMP session id ({@code simpSessionId}) is the WebSocket session id.
 */
@Component
public class SessionRegistry implements WebSocketHandlerDecoratorFactory {
    private static final Logger log = LoggerFactory.getLogger(SessionRegistry.class);

    /** The user a session authenticated as, and the party topic it subscribed to. */
    public record Subscription(UUID partyId, AuthUser user) {
    }

    private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                sockets.put(session.getId(), session);
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                forget(session.getId());
                super.afterConnectionClosed(session, status);
            }
        };
    }

    /** Called when a party-topic SUBSCRIBE has passed the access check. */
    public void subscribed(String sessionId, UUID partyId, AuthUser user) {
        if (sessionId != null) {
            subscriptions.put(sessionId, new Subscription(partyId, user));
        }
    }

    /** Ids of sessions whose socket is open right now; sessions found closed are dropped. */
    public Set<String> openSessionIds() {
        sockets.values().removeIf(s -> !s.isOpen());
        subscriptions.keySet().retainAll(sockets.keySet());
        return Set.copyOf(sockets.keySet());
    }

    /** This pod's open sessions subscribed to a party, by session id. */
    public Map<String, Subscription> subscribersOf(UUID partyId) {
        return subscriptions.entrySet().stream()
                .filter(e -> e.getValue().partyId().equals(partyId) && sockets.containsKey(e.getKey()))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Closes the socket; the normal disconnect handling (presence, host-away) then runs. */
    public void close(String sessionId, String reason) {
        WebSocketSession session = sockets.get(sessionId);
        if (session == null) {
            return;
        }
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
        } catch (IOException e) {
            log.debug("Closing session {} failed: {}", sessionId, e.getMessage());
        }
        forget(sessionId);
    }

    private void forget(String sessionId) {
        sockets.remove(sessionId);
        subscriptions.remove(sessionId);
    }
}
