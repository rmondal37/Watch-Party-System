package com.watchparty.service.service;

import com.watchparty.common.PartyStatus;
import com.watchparty.common.PlaybackState;
import com.watchparty.service.config.AppProperties;
import com.watchparty.service.domain.PartyPresence;
import com.watchparty.service.domain.WatchParty;
import com.watchparty.service.repo.WatchPartyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Time-based transitions. Runs on every pod; each transition re-checks its condition under a row lock,
 * so when several pods find the same party only one of them changes it.
 */
@Component
public class LifecycleScheduler {
    private static final Logger log = LoggerFactory.getLogger(LifecycleScheduler.class);

    private final WatchPartyRepository parties;
    private final PartyStateService state;
    private final PresenceService presence;
    private final AppProperties props;
    private final Clock clock;
    private final Map<UUID, String> hostMissingLastTick = new ConcurrentHashMap<>();

    public LifecycleScheduler(WatchPartyRepository parties, PartyStateService state, PresenceService presence,
                              AppProperties props, Clock clock) {
        this.parties = parties;
        this.state = state;
        this.presence = presence;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.lifecycle-interval-ms}", initialDelayString = "${app.lifecycle-interval-ms}")
    public void tick() {
        Instant now = clock.instant();
        handleDeadSessions(presence.removeStale());
        forEach(parties.findHostDisconnectedBefore(PartyStatus.HOST_DISCONNECTED, now.minus(props.hostGrace())),
                state::expireHostGrace);
        forEach(parties.findPastScheduledEnd(now), state::endIfPastSchedule);
        forEach(parties.findByStatusAndPlaybackState(PartyStatus.IN_PROGRESS, PlaybackState.PLAYING).stream()
                .map(WatchParty::getId).toList(), state::endIfVideoFinished);
        detectMissingHosts();
    }

    /**
     * Safety net for host disconnects that no event reported (e.g. the pod holding the host's socket was
     * shut down before its debounce timer fired). A party whose active host session is not alive on two
     * consecutive ticks (5s apart, longer than a page refresh takes) is treated as "host away".
     */
    private void detectMissingHosts() {
        Map<UUID, String> seenNow = new HashMap<>();
        for (WatchParty p : parties.findByStatus(PartyStatus.IN_PROGRESS)) {
            String sid = p.getActiveHostSessionId();
            if (sid != null && presence.isAlive(sid)) {
                continue;
            }
            String key = sid == null ? "" : sid;
            if (key.equals(hostMissingLastTick.get(p.getId()))) {
                safely(() -> state.hostSessionGone(p.getId(), sid, null)); // when it vanished is unknown
            } else {
                seenNow.put(p.getId(), key);
            }
        }
        hostMissingLastTick.clear();
        hostMissingLastTick.putAll(seenNow);
    }

    /** After a crash, this pod's old sessions are gone; treat them like disconnects. */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        handleDeadSessions(presence.removeLeftoversOfThisPod());
    }

    private void handleDeadSessions(Collection<PartyPresence> dead) {
        Set<UUID> affected = new LinkedHashSet<>();
        for (PartyPresence row : dead) {
            affected.add(row.getWatchPartyId());
            if (row.isHost()) {
                safely(() -> state.hostSessionGone(row.getWatchPartyId(), row.getSessionId(), row.getLastSeen()));
            }
        }
        affected.forEach(id -> safely(() -> presence.publishPresence(id)));
    }

    private void forEach(Collection<UUID> ids, Consumer<UUID> action) {
        ids.forEach(id -> safely(() -> action.accept(id)));
    }

    private void safely(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            log.warn("Lifecycle step failed: {}", e.getMessage());
        }
    }
}
