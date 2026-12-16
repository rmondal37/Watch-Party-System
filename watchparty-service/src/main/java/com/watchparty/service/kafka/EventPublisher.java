package com.watchparty.service.kafka;

import com.watchparty.common.ChatEvent;
import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.Topics;
import com.watchparty.service.realtime.LocalBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends events to Kafka so that every WatchParty Service pod can push them to its own sockets.
 *
 * <p>Services publish Spring application events; this listener runs only after the DB transaction
 * commits ({@code fallbackExecution} covers calls made outside a transaction). If Kafka is unavailable,
 * the event is still delivered to sockets on this pod, and other pods catch up via the next heartbeat
 * (the browser re-joins when it sees a newer {@code stateVersion}).
 */
@Component
public class EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(EventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final LocalBroadcaster local;

    public EventPublisher(KafkaTemplate<String, String> kafka, LocalBroadcaster local) {
        this.kafka = kafka;
        this.local = local;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onPartyEvent(PartyEvent event) {
        send(Topics.ELAPSED_TIMESTAMP, event.watchPartyId(), event);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void onChatEvent(ChatEvent event) {
        send(Topics.PARTY_CHAT, event.watchPartyId(), event);
    }

    private void send(String topic, String key, Object event) {
        try {
            kafka.send(topic, key, Json.write(event)).whenComplete((result, error) -> {
                if (error != null) {
                    fallback(topic, key, event, error);
                }
            });
        } catch (RuntimeException e) {
            fallback(topic, key, event, e);
        }
    }

    private void fallback(String topic, String partyId, Object event, Throwable error) {
        log.warn("Kafka unavailable for {} ({}); delivering to this pod only", topic, error.getMessage());
        local.broadcast(partyId, event);
    }
}
