package com.watchparty.common;

/** Kafka topic names. Both are keyed by watchPartyId so a party's events stay ordered on one partition. */
public final class Topics {
    /**
     * HLD topic. Carries the party's playback timeline: host heartbeats (from Streaming Platform)
     * and every playback / lifecycle change (from WatchParty Service).
     */
    public static final String ELAPSED_TIMESTAMP = "elapsed_timestamp";

    /** Ephemeral chat, reactions and presence fan-out across WatchParty Service pods (1 min retention). */
    public static final String PARTY_CHAT = "party_chat";

    private Topics() {
    }
}
