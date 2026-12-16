package com.watchparty.service.realtime;

import com.watchparty.service.config.AppProperties;
import com.watchparty.service.service.PartyStateService;
import com.watchparty.service.service.PresenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Clock;
import java.time.Instant;

/**
 * A socket closed (tab closed, network lost, STOMP heartbeat missed). Removes its presence; if it was the
 * host, checks again after a short debounce so a page refresh does not count as "host away".
 */
@Component
public class SessionEventsListener {
    private static final Logger log = LoggerFactory.getLogger(SessionEventsListener.class);

    private final PresenceService presence;
    private final PartyStateService state;
    private final TaskScheduler scheduler;
    private final AppProperties props;
    private final Clock clock;

    public SessionEventsListener(PresenceService presence, PartyStateService state, @Qualifier("taskScheduler") TaskScheduler scheduler,
                                 AppProperties props, Clock clock) {
        this.presence = presence;
        this.state = state;
        this.scheduler = scheduler;
        this.props = props;
        this.clock = clock;
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        String sessionId = event.getSessionId();
        Instant closedAt = clock.instant();
        presence.leave(sessionId).ifPresent(row -> {
            presence.publishPresence(row.getWatchPartyId());
            if (row.isHost()) {
                log.info("Host session {} closed; checking again in {}", sessionId, props.hostReconnectDebounce());
                scheduler.schedule(() -> {
                    try {
                        state.hostSessionGone(row.getWatchPartyId(), sessionId, closedAt);
                    } catch (RuntimeException e) {
                        log.warn("Host disconnect handling failed: {}", e.getMessage());
                    }
                }, clock.instant().plus(props.hostReconnectDebounce()));
            }
        });
    }
}
