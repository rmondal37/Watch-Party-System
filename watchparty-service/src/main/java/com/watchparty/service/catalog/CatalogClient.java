package com.watchparty.service.catalog;

import com.watchparty.common.Video;

import java.util.Optional;

/** Looks up existing platform videos (owned by Streaming Platform). */
public interface CatalogClient {
    Optional<Video> find(String videoId);
}
