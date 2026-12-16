package com.watchparty.service.service;

import com.watchparty.common.PlaybackState;
import com.watchparty.service.domain.WatchParty;

import java.time.Duration;
import java.time.Instant;

/**
 * Where the video is "now". {@code time_elapsed} alone is not enough for a late joiner: if the party is
 * playing, the position has advanced since {@code state_updated_at}.
 */
public final class PlaybackMath {
    private PlaybackMath() {
    }

    public static long positionAt(WatchParty party, Instant now) {
        return positionAt(party.getTimeElapsedMs(), party.getPlaybackState(), party.getStateUpdatedAt(), now);
    }

    public static long positionAt(long timeElapsedMs, PlaybackState state, Instant stateUpdatedAt, Instant now) {
        if (state != PlaybackState.PLAYING || stateUpdatedAt == null) {
            return timeElapsedMs;
        }
        return timeElapsedMs + Math.max(0, Duration.between(stateUpdatedAt, now).toMillis());
    }

    /** Live edge of a simulated live stream: it started at {@code liveStartedAt} and loops every {@code durationMs}. */
    public static long liveEdge(long liveStartedAt, long durationMs, Instant now) {
        long sinceStart = Math.max(0, now.toEpochMilli() - liveStartedAt);
        return durationMs > 0 ? sinceStart % durationMs : sinceStart;
    }
}
