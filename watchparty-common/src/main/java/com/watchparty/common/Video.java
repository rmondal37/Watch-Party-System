package com.watchparty.common;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An existing platform video (owned by Streaming Platform's catalog).
 *
 * @param liveStartedAt LIVE only: epoch ms at which the (simulated) stream started. The live edge is
 *                      {@code (now - liveStartedAt) mod duration}; it is a fixed constant so every pod and
 *                      every browser computes the same edge.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Video(String id, String title, String url, VideoType type, long durationSec, Long liveStartedAt,
                    String thumbnailUrl) {

    @JsonIgnore
    public long durationMs() {
        return durationSec * 1000;
    }

    @JsonIgnore
    public boolean isLive() {
        return type == VideoType.LIVE;
    }
}
