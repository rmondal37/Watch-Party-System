package com.watchparty.common;

public enum PartyEventType {
    /** Periodic position report from the host player, published by Streaming Platform. */
    HEARTBEAT,
    START,
    PLAY,
    PAUSE,
    SEEK,
    /** Host's only session dropped; the party is paused and will end at {@code deadline}. */
    HOST_AWAY,
    /** Host came back within the grace period. */
    HOST_BACK,
    /** Host reconnected from a new session (same device); older host sessions must stop controlling. */
    HOST_TAKEOVER,
    ENDED
}
