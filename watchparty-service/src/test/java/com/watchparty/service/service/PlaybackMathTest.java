package com.watchparty.service.service;

import com.watchparty.common.PlaybackState;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Late-join position math: time_elapsed alone is not enough, state_updated_at matters when playing. */
class PlaybackMathTest {
    private final Instant t0 = Instant.parse("2026-01-01T10:00:00Z");

    @Test
    void pausedPartyStaysAtTimeElapsed() {
        assertThat(PlaybackMath.positionAt(42_000, PlaybackState.PAUSED, t0, t0.plusSeconds(600))).isEqualTo(42_000);
    }

    @Test
    void playingPartyAdvancesWithWallClock() {
        assertThat(PlaybackMath.positionAt(42_000, PlaybackState.PLAYING, t0, t0.plusSeconds(90))).isEqualTo(132_000);
    }

    @Test
    void clockGoingBackwardsNeverRewinds() {
        assertThat(PlaybackMath.positionAt(42_000, PlaybackState.PLAYING, t0, t0.minusSeconds(5))).isEqualTo(42_000);
    }

    @Test
    void liveEdgeLoopsOverDuration() {
        long start = t0.toEpochMilli();
        assertThat(PlaybackMath.liveEdge(start, 100_000, t0.plusMillis(30_000))).isEqualTo(30_000);
        assertThat(PlaybackMath.liveEdge(start, 100_000, t0.plusMillis(250_000))).isEqualTo(50_000);
    }
}
