package com.watchparty.service.kafka;

import com.watchparty.common.ChatEvent;
import com.watchparty.common.ChatEventType;
import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.Topics;
import com.watchparty.service.realtime.AccessRevoker;
import com.watchparty.service.realtime.LocalBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Fan-out across pods: each pod has its own consumer group, so it receives every event and pushes it
 * to the sockets connected to it. Starts from "latest": old events are of no use to live sockets.
 */
@Component
public class BroadcastConsumer {
    private static final Logger log = LoggerFactory.getLogger(BroadcastConsumer.class);

    private final LocalBroadcaster local;
    private final AccessRevoker revoker;

    public BroadcastConsumer(LocalBroadcaster local, AccessRevoker revoker) {
        this.local = local;
        this.revoker = revoker;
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
            if (event.type() == ChatEventType.PRESENCE) {
                // e.g. after an allowList change: close local sockets of users who lost access before fan-out
                revoker.recheck(UUID.fromString(event.watchPartyId()));
            }
            local.broadcast(event.watchPartyId(), event);
        } catch (IllegalArgumentException e) {
            log.warn("Skipping malformed message on {}", Topics.PARTY_CHAT);
        }
    }
}
