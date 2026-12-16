package com.watchparty.streaming;

import com.watchparty.common.Video;
import com.watchparty.common.VideoType;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Stand-in for the platform's existing catalog: open Blender Foundation films hosted on Wikimedia Commons
 * as VP9 WebM, which every Chromium/Firefox build can play (needs internet). To use local files instead,
 * put them in {@code frontend/public/videos} and point {@code url} at {@code http://localhost:5173/videos/<file>}.
 *
 * <p>The LIVE entry is simulated: a looping video whose "live edge" is {@code (now - LIVE_EPOCH) mod duration}.
 * Durations must match the media (the server uses them to detect "video finished").
 */
@Component
public class VideoCatalog {
    /** Fixed so that every pod and every browser computes the same live edge. 2026-01-01T00:00:00Z. */
    public static final long LIVE_EPOCH = 1767225600000L;
    private static final String COMMONS = "https://upload.wikimedia.org/wikipedia/commons/transcoded/";

    private final Map<String, Video> videos = new LinkedHashMap<>();

    public VideoCatalog() {
        add(new Video("big-buck-bunny", "Big Buck Bunny", COMMONS
                + "c/c0/Big_Buck_Bunny_4K.webm/Big_Buck_Bunny_4K.webm.480p.vp9.webm", VideoType.VOD, 634, null, null));
        add(new Video("sintel", "Sintel", COMMONS
                + "f/f1/Sintel_movie_4K.webm/Sintel_movie_4K.webm.480p.vp9.webm", VideoType.VOD, 888, null, null));
        add(new Video("elephants-dream", "Elephants Dream", COMMONS
                + "a/a2/Elephants_Dream_%282006%29.webm/Elephants_Dream_%282006%29.webm.480p.vp9.webm",
                VideoType.VOD, 658, null, null));
        add(new Video("short-clip", "Big Buck Bunny, 10 second clip (demo: video finished)",
                "https://test-videos.co.uk/vids/bigbuckbunny/webm/vp9/360/Big_Buck_Bunny_360_10s_1MB.webm",
                VideoType.VOD, 10, null, null));
        add(new Video("live-channel", "Tears of Steel: Live Channel (simulated live)", COMMONS
                + "1/10/Tears_of_Steel_in_4k_-_Official_Blender_Foundation_release.webm/"
                + "Tears_of_Steel_in_4k_-_Official_Blender_Foundation_release.webm.480p.vp9.webm",
                VideoType.LIVE, 734, LIVE_EPOCH, null));
    }

    private void add(Video v) {
        videos.put(v.id(), v);
    }

    public List<Video> all() {
        return List.copyOf(videos.values());
    }

    public Optional<Video> find(String id) {
        return Optional.ofNullable(videos.get(id));
    }
}
