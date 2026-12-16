package com.watchparty.common;

/** Party lifecycle (see docs/PLAN.md section 2). Separate from {@link PlaybackState}. */
public enum PartyStatus {
    SCHEDULED,
    IN_PROGRESS,
    HOST_DISCONNECTED,
    ENDED
}
