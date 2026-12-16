package com.watchparty.service.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One open WebSocket session in a party. Shared across pods; refreshed every few seconds by its pod. */
@Entity
@Table(name = "party_presence")
public class PartyPresence {
    @Id
    @Column(name = "session_id")
    private String sessionId;

    @Column(name = "pod_id", nullable = false)
    private String podId;

    @Column(name = "watch_party_id", nullable = false)
    private UUID watchPartyId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "device_id", nullable = false)
    private String deviceId;

    @Column(name = "is_host", nullable = false)
    private boolean host;

    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;

    @Column(name = "last_seen", nullable = false)
    private Instant lastSeen;

    protected PartyPresence() {
    }

    public PartyPresence(String sessionId, String podId, UUID watchPartyId, UUID userId, String deviceId,
                         boolean host, Instant now) {
        this.sessionId = sessionId;
        this.podId = podId;
        this.watchPartyId = watchPartyId;
        this.userId = userId;
        this.deviceId = deviceId;
        this.host = host;
        this.connectedAt = now;
        this.lastSeen = now;
    }

    public String getSessionId() { return sessionId; }
    public String getPodId() { return podId; }
    public UUID getWatchPartyId() { return watchPartyId; }
    public UUID getUserId() { return userId; }
    public String getDeviceId() { return deviceId; }
    public boolean isHost() { return host; }
    public Instant getLastSeen() { return lastSeen; }
}
