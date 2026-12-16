package com.watchparty.service.kafka;

import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.PartyEventType;
import com.watchparty.common.Topics;
import com.watchparty.service.service.PartyStateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * HLD arrow "Kafka elapsed_timestamp -> WatchParty Service": stores the host's elapsed time in
 * {@code watch_parties.time_elapsed_ms}. Shared consumer group, so each heartbeat is written by one pod.
 */
@Component
public class PersistConsumer {
    private static final Logger log = LoggerFactory.getLogger(PersistConsumer.class);

    private final PartyStateService state;

    public PersistConsumer(PartyStateService state) {
        this.state = state;
    }

    @KafkaListener(topics = Topics.ELAPSED_TIMESTAMP, groupId = "wp-persist")
    public void onMessage(String json) {
        PartyEvent event;
        try {
            event = Json.read(json, PartyEvent.class);
        } catch (IllegalArgumentException e) {
            log.warn("Skipping malformed message on {}", Topics.ELAPSED_TIMESTAMP);
            return;
        }
        if (event.type() == PartyEventType.HEARTBEAT && !state.applyHeartbeat(event)) {
            log.debug("Ignored stale heartbeat for party {} (version {})", event.watchPartyId(), event.stateVersion());
        }
    }
}
