package com.watchparty.service.kafka;

import com.watchparty.common.ChatEvent;
import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.Topics;
import com.watchparty.service.realtime.LocalBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Fan-out across pods: each pod has its own consumer group, so it receives every event and pushes it
 * to the sockets connected to it. Starts from "latest": old events are of no use to live sockets.
 */
@Component
public class BroadcastConsumer {
    private static final Logger log = LoggerFactory.getLogger(BroadcastConsumer.class);

    private final LocalBroadcaster local;

    public BroadcastConsumer(LocalBroadcaster local) {
        this.local = local;
    }

    @KafkaListener(topics = Topics.ELAPSED_TIMESTAMP, groupId = "${app.broadcast-group}",
            properties = "auto.offset.reset=latest")
    public void onPartyEvent(String json) {
        try {
            PartyEvent event = Json.read(json, PartyEvent.class);
            local.broadcast(event.watchPartyId(), event);
        } catch (IllegalArgumentException e) {
            log.warn("Skipping malformed message on {}", Topics.ELAPSED_TIMESTAMP);
        }
    }

    @KafkaListener(topics = Topics.PARTY_CHAT, groupId = "${app.chat-group}",
            properties = "auto.offset.reset=latest")
    public void onChatEvent(String json) {
        try {
            ChatEvent event = Json.read(json, ChatEvent.class);
            local.broadcast(event.watchPartyId(), event);
        } catch (IllegalArgumentException e) {
            log.warn("Skipping malformed message on {}", Topics.PARTY_CHAT);
        }
    }
}
