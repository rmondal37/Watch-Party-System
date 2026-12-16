package com.watchparty.service.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** HLD entity: Link {id, url, watchPartyId}. {@code url} holds the short code; the share URL is {@code <frontend>/w/<url>}. */
@Entity
@Table(name = "links")
public class Link {
    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String url;

    @Column(name = "watch_party_id", nullable = false)
    private UUID watchPartyId;

    protected Link() {
    }

    public Link(UUID id, String url, UUID watchPartyId) {
        this.id = id;
        this.url = url;
        this.watchPartyId = watchPartyId;
    }

    public UUID getId() { return id; }
    public String getUrl() { return url; }
    public UUID getWatchPartyId() { return watchPartyId; }
}
