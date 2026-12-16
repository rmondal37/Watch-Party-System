package com.watchparty.service.realtime;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/** Pushes an event to the sockets of one party that are connected to <em>this</em> pod. */
@Component
public class LocalBroadcaster {
    private final SimpMessagingTemplate messaging;

    public LocalBroadcaster(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    public static String topic(String partyId) {
        return "/topic/party." + partyId;
    }

    public void broadcast(String partyId, Object event) {
        messaging.convertAndSend(topic(partyId), event);
    }
}
