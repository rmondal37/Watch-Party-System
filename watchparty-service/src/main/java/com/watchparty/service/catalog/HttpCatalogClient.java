package com.watchparty.service.catalog;

import com.watchparty.common.Video;
import com.watchparty.service.api.ApiException;
import com.watchparty.service.config.AppProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Calls Streaming Platform's catalog. Catalog entries are immutable, so they are cached forever. */
@Component
public class HttpCatalogClient implements CatalogClient {
    private final RestClient http;
    private final Map<String, Video> cache = new ConcurrentHashMap<>();

    public HttpCatalogClient(RestClient.Builder builder, AppProperties props) {
        this.http = builder.baseUrl(props.streamingPlatformUrl()).build();
    }

    @Override
    public Optional<Video> find(String videoId) {
        Video cached = cache.get(videoId);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            Video video = http.get().uri("/api/stream/videos/{id}", videoId).retrieve().body(Video.class);
            if (video != null) {
                cache.put(videoId, video);
            }
            return Optional.ofNullable(video);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CATALOG_UNAVAILABLE",
                    "Streaming Platform is not reachable");
        }
    }
}
