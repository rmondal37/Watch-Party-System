package com.watchparty.service.service;

import com.watchparty.common.AuthUser;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.PartyEventType;
import com.watchparty.common.PartyStatus;
import com.watchparty.common.PlaybackState;
import com.watchparty.common.Video;
import com.watchparty.service.api.ApiException;
import com.watchparty.service.catalog.CatalogClient;
import com.watchparty.service.config.AppProperties;
import com.watchparty.service.domain.Link;
import com.watchparty.service.domain.WatchParty;
import com.watchparty.service.repo.LinkRepository;
import com.watchparty.service.repo.UserRepository;
import com.watchparty.service.repo.WatchPartyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The party state machine (docs/PLAN.md section 2). Every transition:
 * <ol>
 *   <li>locks the party row ({@code SELECT ... FOR UPDATE}) so pods never race,</li>
 *   <li>re-checks its precondition under the lock (so a transition attempted by two pods happens once),</li>
 *   <li>writes the new state and bumps {@code version},</li>
 *   <li>publishes a {@link PartyEvent}; it goes to Kafka only after the transaction commits
 *       (see {@code kafka.EventPublisher}), so a late joiner reading the DB is never behind an event.</li>
 * </ol>
 */
@Service
public class PartyStateService {
    private static final Logger log = LoggerFactory.getLogger(PartyStateService.class);
    /** A VOD within this distance of its end counts as finished. */
    private static final long END_TOLERANCE_MS = 500;

    private final WatchPartyRepository parties;
    private final UserRepository users;
    private final LinkRepository links;
    private final AccessService access;
    private final PresenceService presence;
    private final CatalogClient catalog;
    private final ApplicationEventPublisher events;
    private final AppProperties props;
    private final Clock clock;

    public PartyStateService(WatchPartyRepository parties, UserRepository users, LinkRepository links,
                             AccessService access, PresenceService presence, CatalogClient catalog,
                             ApplicationEventPublisher events, AppProperties props, Clock clock) {
        this.parties = parties;
        this.users = users;
        this.links = links;
        this.access = access;
        this.presence = presence;
        this.catalog = catalog;
        this.events = events;
        this.props = props;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ join

    /**
     * A WebSocket session joins a party. Enforces the allowList, refuses ended parties, applies the
     * "host uses a single device" rule, brings a returning host back, records presence and returns
     * the snapshot the client starts from.
     */
    @Transactional
    public Snapshot join(UUID partyId, AuthUser user, String deviceId, String sessionId) {
        WatchParty party = lock(partyId);
        access.requireAccess(party, user);
        if (party.getStatus() == PartyStatus.ENDED) {
            throw ApiException.gone("PARTY_ENDED", "This watch party has ended");
        }
        Instant now = clock.instant();
        boolean isHost = party.isCreator(UUID.fromString(user.userId()));
        PartyEvent event = null;

        if (isHost) {
            String current = party.getActiveHostSessionId();
            boolean otherSessionAlive = current != null && !current.equals(sessionId) && presence.isAlive(current);
            if (otherSessionAlive && !deviceId.equals(party.getActiveHostDeviceId())) {
                throw ApiException.conflict("HOST_ACTIVE_ELSEWHERE",
                        "You are already hosting this watch party on another device");
            }
            // Same device (page refresh / second tab / network blip) or no live host session: take over.
            party.setActiveHostDeviceId(deviceId);
            party.setActiveHostSessionId(sessionId);
            if (party.getStatus() == PartyStatus.HOST_DISCONNECTED) {
                party.setStatus(PartyStatus.IN_PROGRESS);
                party.setHostDisconnectedAt(null);
                party.bumpVersion(); // still PAUSED; the host presses Play when ready
                event = event(PartyEventType.HOST_BACK, party, party.getTimeElapsedMs(), now, user.userId());
                log.info("Host is back in party {}", partyId);
            } else if (otherSessionAlive) {
                event = event(PartyEventType.HOST_TAKEOVER, party, PlaybackMath.positionAt(party, now), now,
                        user.userId());
            }
        }

        presence.join(sessionId, partyId, UUID.fromString(user.userId()), deviceId, isHost);
        if (event != null) {
            events.publishEvent(event);
        }
        presence.publishPresence(partyId);
        return snapshot(party, isHost, sessionId, now);
    }

    // ------------------------------------------------------------------ host controls

    /** Host-only playback control. Authorised on the server; hiding the buttons in the UI is not enough. */
    @Transactional
    public void control(UUID partyId, AuthUser user, String sessionId, ControlCommand cmd) {
        if (cmd == null || cmd.action() == null) {
            throw ApiException.badRequest("INVALID_COMMAND", "action is required");
        }
        WatchParty party = lock(partyId);
        if (!party.isCreator(UUID.fromString(user.userId()))) {
            throw ApiException.forbidden("NOT_HOST", "Only the host can control playback");
        }
        if (party.getStatus() == PartyStatus.ENDED) {
            throw ApiException.gone("PARTY_ENDED", "This watch party has ended");
        }
        if (!sessionId.equals(party.getActiveHostSessionId())) {
            throw ApiException.conflict("HOST_ACTIVE_ELSEWHERE",
                    "Playback is controlled from your other session");
        }

        Video video = video(party);
        Instant now = clock.instant();
        long current = clamp(PlaybackMath.positionAt(party, now), video);
        PartyEventType type;

        switch (cmd.action()) {
            case START -> {
                if (party.getStatus() != PartyStatus.SCHEDULED) {
                    throw ApiException.conflict("ALREADY_STARTED", "The watch party has already started");
                }
                party.setStatus(PartyStatus.IN_PROGRESS);
                long start = video.isLive() ? liveEdge(video, now) : 0;
                party.changePlayback(PlaybackState.PLAYING, start, now);
                type = PartyEventType.START;
            }
            case PLAY -> {
                requireInProgress(party);
                // Live: resuming always jumps back to the live edge.
                long pos = video.isLive() ? liveEdge(video, now) : position(cmd, current, video);
                party.changePlayback(PlaybackState.PLAYING, pos, now);
                type = PartyEventType.PLAY;
            }
            case PAUSE -> {
                requireInProgress(party);
                party.changePlayback(PlaybackState.PAUSED, position(cmd, current, video), now);
                type = PartyEventType.PAUSE;
            }
            case SEEK -> {
                requireInProgress(party);
                if (video.isLive()) {
                    throw ApiException.badRequest("SEEK_NOT_ALLOWED", "Seeking is not allowed in a live stream");
                }
                if (cmd.positionMs() == null) {
                    throw ApiException.badRequest("INVALID_POSITION", "positionMs is required to seek");
                }
                party.changePlayback(party.getPlaybackState(), position(cmd, current, video), now);
                type = PartyEventType.SEEK;
            }
            case END -> {
                party.end("HOST_ENDED", current, now);
                type = PartyEventType.ENDED;
            }
            default -> throw ApiException.badRequest("INVALID_COMMAND", "Unknown action");
        }
        events.publishEvent(event(type, party, party.getTimeElapsedMs(), now, user.userId()));
    }

    // ------------------------------------------------------------------ host disconnect / timers

    /**
     * Called a few seconds after the host's socket closed (debounced, so a page refresh is not
     * "host away"), and by the scheduler for sessions of crashed pods. {@code sessionId} may be null
     * (an in-progress party that has no host session at all). {@code lastAliveAt} is when the host was last
     * known to be connected (socket close time, or the presence row's last refresh); null if unknown.
     */
    @Transactional
    public void hostSessionGone(UUID partyId, String sessionId, Instant lastAliveAt) {
        WatchParty party = parties.findByIdForUpdate(partyId).orElse(null);
        if (party == null || !Objects.equals(sessionId, party.getActiveHostSessionId()) || presence.isAlive(sessionId)) {
            return; // host already reconnected with a newer session, or the session is still alive
        }
        party.setActiveHostSessionId(null);
        if (party.getStatus() != PartyStatus.IN_PROGRESS) {
            return; // in the lobby (SCHEDULED) a missing host is fine
        }
        Instant now = clock.instant();
        // Freeze the video where the host was when they dropped, not where it would be by the time we noticed
        // (3s debounce, or up to ~35s via the scheduler). Without a known time, use the last heartbeat as is.
        long pos = clamp(lastAliveAt == null ? party.getTimeElapsedMs()
                : PlaybackMath.positionAt(party, lastAliveAt.isBefore(now) ? lastAliveAt : now), video(party));
        party.setStatus(PartyStatus.HOST_DISCONNECTED);
        party.setHostDisconnectedAt(now);
        party.changePlayback(PlaybackState.PAUSED, pos, now);
        log.info("Host left party {}; ending at {} unless they return", partyId, now.plus(props.hostGrace()));
        events.publishEvent(event(PartyEventType.HOST_AWAY, party, pos, now, null));
    }

    @Transactional
    public void expireHostGrace(UUID partyId) {
        WatchParty party = lock(partyId);
        Instant now = clock.instant();
        if (party.getStatus() == PartyStatus.HOST_DISCONNECTED
                && !party.getHostDisconnectedAt().plus(props.hostGrace()).isAfter(now)) {
            endBySystem(party, "HOST_TIMEOUT", party.getTimeElapsedMs(), now);
        }
    }

    @Transactional
    public void endIfPastSchedule(UUID partyId) {
        WatchParty party = lock(partyId);
        Instant now = clock.instant();
        if (party.getStatus() != PartyStatus.ENDED && party.getScheduledEndTime().isBefore(now)) {
            String reason = party.getStatus() == PartyStatus.SCHEDULED ? "NEVER_STARTED" : "SCHEDULE_ENDED";
            long pos = party.getStatus() == PartyStatus.SCHEDULED ? 0
                    : clamp(PlaybackMath.positionAt(party, now), video(party));
            endBySystem(party, reason, pos, now);
        }
    }

    @Transactional
    public void endIfVideoFinished(UUID partyId) {
        WatchParty party = lock(partyId);
        Instant now = clock.instant();
        if (party.getStatus() != PartyStatus.IN_PROGRESS || party.getPlaybackState() != PlaybackState.PLAYING) {
            return;
        }
        Video video = video(party);
        if (!video.isLive() && PlaybackMath.positionAt(party, now) >= video.durationMs() - END_TOLERANCE_MS) {
            endBySystem(party, "VIDEO_FINISHED", video.durationMs(), now);
        }
    }

    // ------------------------------------------------------------------ heartbeats (Kafka)

    /** Persists a host heartbeat from {@code elapsed_timestamp}; stale or foreign heartbeats are ignored. */
    @Transactional
    public boolean applyHeartbeat(PartyEvent e) {
        if (e.positionMs() == null || e.stateVersion() == null || e.serverTs() == null
                || e.playbackState() == null || e.senderUserId() == null) {
            return false;
        }
        try {
            return parties.applyHeartbeat(UUID.fromString(e.watchPartyId()), Math.max(0, e.positionMs()),
                    Instant.ofEpochMilli(e.serverTs()), e.stateVersion(), e.playbackState().name(),
                    UUID.fromString(e.senderUserId())) > 0;
        } catch (IllegalArgumentException badId) {
            return false;
        }
    }

    // ------------------------------------------------------------------ helpers

    private void endBySystem(WatchParty party, String reason, long pos, Instant now) {
        party.end(reason, pos, now);
        log.info("Party {} ended: {}", party.getId(), reason);
        events.publishEvent(event(PartyEventType.ENDED, party, pos, now, null));
    }

    private WatchParty lock(UUID partyId) {
        return parties.findByIdForUpdate(partyId)
                .orElseThrow(() -> ApiException.notFound("PARTY_NOT_FOUND", "Watch party not found"));
    }

    private Video video(WatchParty party) {
        return catalog.find(party.getVideoId())
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "VIDEO_NOT_FOUND",
                        "Video " + party.getVideoId() + " is no longer in the catalog"));
    }

    private void requireInProgress(WatchParty party) {
        switch (party.getStatus()) {
            case IN_PROGRESS -> {
            }
            case SCHEDULED -> throw ApiException.conflict("NOT_STARTED", "Start the watch party first");
            case ENDED -> throw ApiException.gone("PARTY_ENDED", "This watch party has ended");
            default -> throw ApiException.conflict("INVALID_STATE", "Playback cannot be changed right now");
        }
    }

    private static long position(ControlCommand cmd, long current, Video video) {
        if (cmd.positionMs() == null) {
            return current;
        }
        long pos = cmd.positionMs();
        if (pos < 0 || (!video.isLive() && pos > video.durationMs())) {
            throw ApiException.badRequest("INVALID_POSITION", "positionMs is outside the video");
        }
        return pos;
    }

    private static long clamp(long pos, Video video) {
        return video.isLive() ? pos : Math.min(Math.max(0, pos), video.durationMs());
    }

    private static long liveEdge(Video video, Instant now) {
        return PlaybackMath.liveEdge(video.liveStartedAt() == null ? 0 : video.liveStartedAt(), video.durationMs(), now);
    }

    private PartyEvent event(PartyEventType type, WatchParty p, long positionMs, Instant now, String senderUserId) {
        return new PartyEvent(type, p.getId().toString(), positionMs, p.getPlaybackState(), p.getStatus(),
                p.getStateVersion(), now.toEpochMilli(), deadline(p), p.getEndedReason(), p.getActiveHostSessionId(),
                senderUserId);
    }

    private Long deadline(WatchParty p) {
        return p.getStatus() == PartyStatus.HOST_DISCONNECTED && p.getHostDisconnectedAt() != null
                ? p.getHostDisconnectedAt().plus(props.hostGrace()).toEpochMilli()
                : null;
    }

    private Snapshot snapshot(WatchParty party, boolean isHost, String sessionId, Instant now) {
        Video video = video(party);
        String creatorName = users.findById(party.getCreatorId()).map(u -> u.getName()).orElse("Host");
        String linkUrl = links.findFirstByWatchPartyId(party.getId())
                .map(Link::getUrl).map(code -> props.frontendBaseUrl() + "/w/" + code).orElse(null);
        return new Snapshot(party.getId().toString(), linkUrl, party.getCreatorId().toString(), creatorName, isHost,
                sessionId, party.getStatus(), party.getPlaybackState(), clamp(PlaybackMath.positionAt(party, now), video),
                now.toEpochMilli(), party.getStateVersion(), deadline(party), party.getEndedReason(),
                party.getScheduledStartTime(), party.getScheduledEndTime(), video,
                presence.participants(party.getId()));
    }
}
