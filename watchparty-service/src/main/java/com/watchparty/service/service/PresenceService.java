package com.watchparty.service.service;

import com.watchparty.common.ChatEvent;
import com.watchparty.common.ChatEventType;
import com.watchparty.common.Participant;
import com.watchparty.service.config.AppProperties;
import com.watchparty.service.domain.PartyPresence;
import com.watchparty.service.realtime.SessionRegistry;
import com.watchparty.service.repo.PresenceRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Who is connected, shared by all pods through the {@code party_presence} table. Each pod refreshes
 * {@code last_seen} for its own sessions; rows that stop being refreshed belong to a dead pod.
 */
@Service
public class PresenceService {
    private final PresenceRepository repo;
    private final ApplicationEventPublisher events;
    private final AppProperties props;
    private final Clock clock;
    private final SessionRegistry sessions;

    public PresenceService(PresenceRepository repo, ApplicationEventPublisher events, AppProperties props, Clock clock,
                           SessionRegistry sessions) {
        this.repo = repo;
        this.events = events;
        this.props = props;
        this.clock = clock;
        this.sessions = sessions;
    }

    @Transactional
    public void join(String sessionId, UUID partyId, UUID userId, String deviceId, boolean host) {
        repo.save(new PartyPresence(sessionId, props.podId(), partyId, userId, deviceId, host, clock.instant()));
    }

    /** Removes a closed session; returns its row so the caller knows which party it was in. */
    @Transactional
    public Optional<PartyPresence> leave(String sessionId) {
        Optional<PartyPresence> row = repo.findById(sessionId);
        row.ifPresent(repo::delete);
        return row;
    }

    public boolean isAlive(String sessionId) {
        return sessionId != null && repo.existsBySessionIdAndLastSeenAfter(sessionId, staleBefore());
    }

    public boolean isJoined(String sessionId, UUID partyId) {
        return repo.existsBySessionIdAndWatchPartyId(sessionId, partyId);
    }

    public List<Participant> participants(UUID partyId) {
        return repo.participants(partyId, staleBefore()).stream()
                .map(r -> new Participant((String) r[0], (String) r[1], (Boolean) r[2], ((Number) r[3]).intValue()))
                .toList();
    }

    /** Tells every pod (via Kafka) the new participant list of a party. */
    public void publishPresence(UUID partyId) {
        events.publishEvent(new ChatEvent(ChatEventType.PRESENCE, UUID.randomUUID().toString(), partyId.toString(),
                null, null, null, null, participants(partyId), clock.millis()));
    }

    @Transactional
    public List<PartyPresence> removeStale() {
        List<PartyPresence> stale = repo.findByLastSeenBefore(staleBefore());
        repo.deleteAll(stale);
        return stale;
    }

    /**
     * Keeps this pod's rows alive, but only for sessions whose socket is still open. A row whose disconnect
     * cleanup was missed or failed is no longer refreshed, goes stale and is removed by the scheduler (which
     * also handles a host that vanished that way).
     */
    @Scheduled(fixedDelayString = "${app.presence-refresh-ms}")
    @Transactional
    public void refreshOwnSessions() {
        Set<String> open = sessions.openSessionIds();
        if (!open.isEmpty()) {
            repo.touchSessions(props.podId(), open, clock.instant());
        }
    }

    /** Removes the presence of users who may no longer be in the party (e.g. taken off the invite list). */
    @Transactional
    public int removeUsers(UUID partyId, Set<UUID> userIds) {
        List<PartyPresence> rows = repo.findByWatchPartyId(partyId).stream()
                .filter(r -> userIds.contains(r.getUserId()))
                .toList();
        repo.deleteAll(rows);
        return rows.size();
    }

    /** Rows left behind by a previous run of this pod (e.g. after a crash) are certainly dead. */
    @Transactional
    public List<PartyPresence> removeLeftoversOfThisPod() {
        List<PartyPresence> rows = repo.findByPodId(props.podId());
        repo.deleteAll(rows);
        return rows;
    }

    private Instant staleBefore() {
        return clock.instant().minus(props.presenceStaleAfter());
    }
}
