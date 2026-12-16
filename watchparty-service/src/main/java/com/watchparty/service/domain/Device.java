package com.watchparty.service.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** HLD entity: Device {deviceId, userId}. A device is one browser profile (id kept in localStorage). */
@Entity
@Table(name = "devices")
public class Device {
    @Id
    @Column(name = "device_id")
    private String deviceId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    protected Device() {
    }

    public Device(String deviceId, UUID userId, Instant lastSeenAt) {
        this.deviceId = deviceId;
        this.userId = userId;
        this.lastSeenAt = lastSeenAt;
    }

    public String getDeviceId() { return deviceId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
