package com.watchparty.service.service;

import com.watchparty.common.Participant;
import com.watchparty.common.PartyStatus;
import com.watchparty.common.PlaybackState;
import com.watchparty.common.Video;

import java.time.Instant;
import java.util.List;

/**
 * Full party state sent to one session when it joins (or re-joins after a reconnect).
 * {@code positionMs} is the position at {@code serverTs}; if PLAYING the client advances it by
 * {@code serverNow - serverTs}. This is how late joiners land at the right timestamp.
 */
public record Snapshot(
        String watchPartyId,
        String linkUrl,
        String creatorId,
        String creatorName,
        boolean host,
        String mySessionId,
        PartyStatus status,
        PlaybackState playbackState,
        long positionMs,
        long serverTs,
        long stateVersion,
        Long deadline,
        String endedReason,
        Instant scheduledStartTime,
        Instant scheduledEndTime,
        Video video,
        List<Participant> participants) {
}
