package com.watchparty.service.domain;

import com.watchparty.common.PartyStatus;
import com.watchparty.common.PlaybackState;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * HLD entity: WatchParty {id, allowList, creator_id, video_id, time_elapsed, scheduled_start_time,
 * scheduled_end_time}. Fields after the divider are additions (see README "Design changes").
 *
 * <p>{@code stateVersion} is maintained by hand (not JPA {@code @Version}) because heartbeats update
 * {@code timeElapsedMs} without changing the playback state, and must not bump it. Concurrent changes
 * are serialised with {@code SELECT ... FOR UPDATE} instead.
 */
@Entity
@Table(name = "watch_parties")
public class WatchParty {
    @Id
    private UUID id;

    @ElementCollection
    @CollectionTable(name = "watch_party_allow_list", joinColumns = @JoinColumn(name = "watch_party_id"))
    @Column(name = "phone_number")
    private Set<String> allowList = new HashSet<>();

    @Column(name = "creator_id", nullable = false)
    private UUID creatorId;

    @Column(name = "video_id", nullable = false)
    private String videoId;

    @Column(name = "time_elapsed_ms", nullable = false)
    private long timeElapsedMs;

    @Column(name = "scheduled_start_time", nullable = false)
    private Instant scheduledStartTime;

    @Column(name = "scheduled_end_time", nullable = false)
    private Instant scheduledEndTime;

    // ---- additions to the HLD ----

    @Enumerated(EnumType.STRING)
    @Column(name = "playback_state", nullable = false)
    private PlaybackState playbackState;

    @Column(name = "state_updated_at", nullable = false)
    private Instant stateUpdatedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PartyStatus status;

    @Column(name = "host_disconnected_at")
    private Instant hostDisconnectedAt;

    @Column(name = "active_host_device_id")
    private String activeHostDeviceId;

    @Column(name = "active_host_session_id")
    private String activeHostSessionId;

    @Column(name = "ended_reason")
    private String endedReason;

    @Column(name = "version", nullable = false)
    private long stateVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected WatchParty() {
    }

    public WatchParty(UUID id, UUID creatorId, String videoId, Instant scheduledStartTime, Instant scheduledEndTime,
                      Set<String> allowList, Instant now) {
        this.id = id;
        this.creatorId = creatorId;
        this.videoId = videoId;
        this.scheduledStartTime = scheduledStartTime;
        this.scheduledEndTime = scheduledEndTime;
        this.allowList = new HashSet<>(allowList);
        this.status = PartyStatus.SCHEDULED;
        this.playbackState = PlaybackState.PAUSED;
        this.timeElapsedMs = 0;
        this.stateUpdatedAt = now;
        this.createdAt = now;
    }

    public boolean isCreator(UUID userId) {
        return creatorId.equals(userId);
    }

    /** Records a new playback state and bumps {@link #stateVersion}. */
    public void changePlayback(PlaybackState state, long positionMs, Instant now) {
        this.playbackState = state;
        this.timeElapsedMs = positionMs;
        this.stateUpdatedAt = now;
        this.stateVersion++;
    }

    public void end(String reason, long positionMs, Instant now) {
        this.status = PartyStatus.ENDED;
        this.endedReason = reason;
        this.activeHostSessionId = null;
        changePlayback(PlaybackState.PAUSED, positionMs, now);
    }

    public UUID getId() { return id; }
    public Set<String> getAllowList() { return allowList; }
    public void setAllowList(Set<String> allowList) { this.allowList.clear(); this.allowList.addAll(allowList); }
    public UUID getCreatorId() { return creatorId; }
    public String getVideoId() { return videoId; }
    public long getTimeElapsedMs() { return timeElapsedMs; }
    public Instant getScheduledStartTime() { return scheduledStartTime; }
    public Instant getScheduledEndTime() { return scheduledEndTime; }
    public PlaybackState getPlaybackState() { return playbackState; }
    public Instant getStateUpdatedAt() { return stateUpdatedAt; }
    public PartyStatus getStatus() { return status; }
    public void setStatus(PartyStatus status) { this.status = status; }
    public Instant getHostDisconnectedAt() { return hostDisconnectedAt; }
    public void setHostDisconnectedAt(Instant hostDisconnectedAt) { this.hostDisconnectedAt = hostDisconnectedAt; }
    public String getActiveHostDeviceId() { return activeHostDeviceId; }
    public void setActiveHostDeviceId(String activeHostDeviceId) { this.activeHostDeviceId = activeHostDeviceId; }
    public String getActiveHostSessionId() { return activeHostSessionId; }
    public void setActiveHostSessionId(String activeHostSessionId) { this.activeHostSessionId = activeHostSessionId; }
    public String getEndedReason() { return endedReason; }
    public long getStateVersion() { return stateVersion; }
    public void bumpVersion() { this.stateVersion++; }
}
