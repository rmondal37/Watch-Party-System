package com.watchparty.service.it;

import com.watchparty.common.Video;
import com.watchparty.common.VideoType;
import com.watchparty.service.catalog.CatalogClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;
import java.util.Optional;

/** Replaces the HTTP call to Streaming Platform in integration tests. */
@Configuration
public class StaticCatalogConfig {
    public static final Map<String, Video> VIDEOS = Map.of(
            "vod-1", new Video("vod-1", "Test VOD", "http://example.test/vod.webm", VideoType.VOD, 600, null, null),
            "short-1", new Video("short-1", "Two seconds", "http://example.test/short.webm", VideoType.VOD, 2, null, null),
            "live-1", new Video("live-1", "Test Live", "http://example.test/live.webm", VideoType.LIVE, 600,
                    1767225600000L, null));

    @Bean
    @Primary
    public CatalogClient staticCatalog() {
        return id -> Optional.ofNullable(VIDEOS.get(id));
    }
}
