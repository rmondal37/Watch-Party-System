package com.watchparty.service.it;

import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.PlaybackState;
import com.watchparty.common.Topics;
import com.watchparty.service.WatchPartyApplication;
import com.watchparty.service.repo.WatchPartyRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end backend test with two WatchParty Service pods sharing one Postgres and one Kafka
 * (Testcontainers). Browsers are simulated with STOMP clients. Alice hosts, Bob is invited, Carol is not.
 * Needs Docker.
 */
class MultiPodIntegrationTest {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    static final KafkaTestContainer KAFKA = new KafkaTestContainer();
    static final String GRACE = "3s";

    static ConfigurableApplicationContext podA;
    static ConfigurableApplicationContext podB;
    static int portA;
    static int portB;
    static String alice;
    static String bob;
    static String carol;
    static String aliceId;

    @BeforeAll
    static void startPods() {
        POSTGRES.start();
        KAFKA.start();
        podA = startPod("pod-a");
        podB = startPod("pod-b");
        portA = port(podA);
        portB = port(podB);
        awaitKafkaAssignments();

        alice = login(portA, "9000000001");
        bob = login(portA, "9000000002");
        carol = login(portB, "9000000003");
        aliceId = (String) ((Map<?, ?>) Http.post(portA, "/api/auth/login", null,
                Map.of("phoneNumber", "9000000001")).body().get("user")).get("id");
    }

    @AfterAll
    static void stopPods() {
        if (podA != null) podA.close();
        if (podB != null) podB.close();
        KAFKA.stop();
        POSTGRES.stop();
    }

    // ------------------------------------------------------------------ REST: create + links

    @Test
    void createValidatesInput() {
        Http.Response res = Http.post(portA, "/api/watchParties", alice, Map.of(
                "videoId", "nope",
                "scheduledStartTime", "2020-01-01T00:00:00Z",
                "scheduledEndTime", "2019-01-01T00:00:00Z",
                "allowList", List.of("12")));
        assertThat(res.status()).isEqualTo(400);
        assertThat(res.str("code")).isEqualTo("VALIDATION_FAILED");
        assertThat(((Map<?, ?>) res.body().get("fields")).keySet().stream().map(Object::toString).toList())
                .contains("videoId", "scheduledStartTime", "scheduledEndTime", "allowList");
    }

    @Test
    void aNewPartyNeedsAtLeastOneInviteeBesidesTheHost() {
        for (List<String> allowList : List.of(List.<String>of(), List.of("9000000001"), List.of("+91 90000 00001"))) {
            Http.Response res = Http.post(portA, "/api/watchParties", alice, Map.of(
                    "videoId", "vod-1",
                    "scheduledStartTime", Instant.now().toString(),
                    "scheduledEndTime", Instant.now().plus(Duration.ofHours(1)).toString(),
                    "allowList", allowList));
            assertThat(res.status()).as("allowList %s", allowList).isEqualTo(400);
            assertThat(((Map<?, ?>) res.body().get("fields")).get("allowList")).asString().contains("at least one");
        }

        // The host's own number is dropped rather than stored; after creation the list may be emptied.
        Party party = createParty("vod-1");
        Http.Response update = Http.put(portA, "/api/watchParties/" + party.id + "/allowList", alice,
                Map.of("allowList", List.of("9000000001", "9000000002")));
        assertThat(update.status()).isEqualTo(200);
        assertThat(((List<?>) update.body().get("allowList")).stream().map(Object::toString).toList()).containsExactly("9000000002");
        Http.Response emptied = Http.put(portA, "/api/watchParties/" + party.id + "/allowList", alice,
                Map.of("allowList", List.of()));
        assertThat(emptied.status()).isEqualTo(200);
        assertThat((List<?>) emptied.body().get("allowList")).isEmpty();
    }

    @Test
    void requiresLogin() {
        assertThat(Http.get(portA, "/api/watchParties", null).status()).isEqualTo(401);
        assertThat(Http.get(portA, "/api/watchParties", "forged.token").status()).isEqualTo(401);
    }

    @Test
    void linkResolution_invitedOk_uninvitedForbidden_unknownNotFound_endedGone() throws Exception {
        Party party = createParty("vod-1");
        assertThat(Http.get(portA, "/api/links/" + party.code, bob).status()).isEqualTo(200);
        assertThat(Http.get(portA, "/api/links/" + party.code, alice).status()).isEqualTo(200);
        Http.Response carolRes = Http.get(portB, "/api/links/" + party.code, carol);
        assertThat(carolRes.status()).isEqualTo(403);
        assertThat(carolRes.str("code")).isEqualTo("NOT_INVITED");
        assertThat(Http.get(portA, "/api/links/doesnotexist", bob).status()).isEqualTo(404);

        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1")) {
            host.join(party.id);
            host.control(party.id, "END", null);
            host.awaitEvent(party.id, "ENDED");
        }
        Http.Response ended = Http.get(portA, "/api/links/" + party.code, bob);
        assertThat(ended.status()).isEqualTo(410);
        assertThat(ended.str("code")).isEqualTo("PARTY_ENDED");
    }

    // ------------------------------------------------------------------ sync across pods

    @Test
    void hostOnPodA_controlsReachViewerOnPodB() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
             StompTestClient viewer = StompTestClient.connect(portB, bob, "bob-device-1")) {
            assertThat(host.join(party.id).get("host")).isEqualTo(true);
            Map<String, Object> snap = viewer.join(party.id);
            assertThat(snap.get("host")).isEqualTo(false);
            assertThat(snap.get("status")).isEqualTo("SCHEDULED");

            host.control(party.id, "START", null);
            Map<String, Object> started = viewer.awaitEvent(party.id, "START");
            assertThat(started.get("status")).isEqualTo("IN_PROGRESS");
            assertThat(started.get("playbackState")).isEqualTo("PLAYING");

            host.control(party.id, "PAUSE", 5_000L);
            Map<String, Object> paused = viewer.awaitEvent(party.id, "PAUSE");
            assertThat(paused.get("playbackState")).isEqualTo("PAUSED");
            assertThat(((Number) paused.get("positionMs")).longValue()).isEqualTo(5_000L);

            host.control(party.id, "SEEK", 120_000L);
            assertThat(((Number) viewer.awaitEvent(party.id, "SEEK").get("positionMs")).longValue()).isEqualTo(120_000L);

            // chat crosses pods too
            viewer.send(party.id, "chat", Map.of("text", "hello from pod B"));
            assertThat(host.await("/topic/party." + party.id, m -> "CHAT".equals(m.get("type"))).get("text"))
                    .isEqualTo("hello from pod B");
        }
    }

    @Test
    void lateJoinerGetsCurrentPosition() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1")) {
            host.join(party.id);
            host.control(party.id, "START", null);
            host.awaitEvent(party.id, "START");
            host.control(party.id, "SEEK", 60_000L);
            host.awaitEvent(party.id, "SEEK");
            Thread.sleep(1500);
            try (StompTestClient late = StompTestClient.connect(portB, bob, "bob-device-1")) {
                Map<String, Object> snap = late.join(party.id);
                long pos = ((Number) snap.get("positionMs")).longValue();
                assertThat(snap.get("playbackState")).isEqualTo("PLAYING");
                assertThat(pos).isBetween(61_000L, 64_000L); // 60s + time since the seek
            }
        }
    }

    // ------------------------------------------------------------------ server-side authorisation

    @Test
    void viewerCannotControlPlayback() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
             StompTestClient viewer = StompTestClient.connect(portA, bob, "bob-device-1")) {
            host.join(party.id);
            viewer.join(party.id);
            viewer.control(party.id, "START", null);
            assertThat(viewer.awaitError("NOT_HOST").get("message")).asString().contains("Only the host");
        }
    }

    @Test
    void removingAnInvitee_disconnectsTheirLiveSessionsOnEveryPod() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
             StompTestClient bobPhone = StompTestClient.connect(portB, bob, "bob-device-1");
             StompTestClient bobLaptop = StompTestClient.connect(portA, bob, "bob-device-2")) {
            host.join(party.id);
            bobPhone.join(party.id);
            bobLaptop.join(party.id);

            Http.Response res = Http.put(portA, "/api/watchParties/" + party.id + "/allowList", alice,
                    Map.of("allowList", List.of()));
            assertThat(res.status()).isEqualTo(200);

            await().atMost(Duration.ofSeconds(10)).until(() -> !bobPhone.isConnected() && !bobLaptop.isConnected());
            assertThat(host.isConnected()).isTrue();
            assertThat(host.await("/topic/party." + party.id, m -> "PRESENCE".equals(m.get("type"))
                    && ((List<?>) m.get("participants")).size() == 1)).isNotNull();
            assertThat(Http.get(portB, "/api/links/" + party.code, bob).status()).isEqualTo(403);

            // Reconnecting does not help: the SUBSCRIBE is refused.
            try (StompTestClient again = StompTestClient.connect(portB, bob, "bob-device-1")) {
                again.subscribe("/topic/party." + party.id);
                assertThat(again.errorFrames.poll(5, java.util.concurrent.TimeUnit.SECONDS)).startsWith("NOT_INVITED");
            }
        }
    }

    @Test
    void presenceRowWithoutAnOpenSocket_goesStaleEvenThoughItsPodIsAlive() throws Exception {
        // e.g. the disconnect cleanup failed: the pod must not keep such a row alive forever
        Party party = createParty("vod-1");
        var jdbc = podA.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        try (StompTestClient viewer = StompTestClient.connect(portA, bob, "bob-device-1")) {
            String realSession = (String) viewer.join(party.id).get("mySessionId");
            UUID bobId = jdbc.queryForObject("select id from users where phone_number = '9000000002'", UUID.class);
            jdbc.update("""
                    insert into party_presence (session_id, pod_id, watch_party_id, user_id, device_id, is_host, connected_at, last_seen)
                    values ('ghost-session', 'pod-a', ?, ?, 'ghost-device', false, now(), now())""",
                    UUID.fromString(party.id), bobId);

            await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                    "select count(*) from party_presence where session_id = 'ghost-session'", Integer.class) == 0);
            assertThat(jdbc.queryForObject("select count(*) from party_presence where session_id = ?",
                    Integer.class, realSession)).isEqualTo(1);
        }
    }

    @Test
    void connectNeedsADeviceRegisteredToTheSameUser() throws Exception {
        assertThatThrownBy(() -> StompTestClient.connectUnregistered(portA, bob, "never-registered-device"))
                .isInstanceOf(Exception.class);
        try (StompTestClient bobsDevice = StompTestClient.connect(portB, bob, "bob-shared-laptop")) {
            assertThat(bobsDevice.isConnected()).isTrue();
        }
        // Carol cannot use Bob's device id without registering it to herself first.
        assertThatThrownBy(() -> StompTestClient.connectUnregistered(portB, carol, "bob-shared-laptop"))
                .isInstanceOf(Exception.class);
    }

    @Test
    void uninvitedUserCannotSubscribe() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient intruder = StompTestClient.connect(portB, carol, "carol-device-1")) {
            intruder.subscribe("/topic/party." + party.id);
            String error = intruder.errorFrames.poll(5, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(error).startsWith("NOT_INVITED");
        }
    }

    @Test
    void seekIsRejectedForLiveContent() throws Exception {
        Party party = createParty("live-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1")) {
            host.join(party.id);
            host.control(party.id, "START", null);
            host.awaitEvent(party.id, "START");
            host.control(party.id, "SEEK", 1_000L);
            host.awaitError("SEEK_NOT_ALLOWED");
        }
    }

    // ------------------------------------------------------------------ host: one device, disconnects

    @Test
    void hostIsLimitedToOneDevice_butSameDeviceMayReconnect() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient first = StompTestClient.connect(portA, alice, "alice-device-1");
             StompTestClient otherDevice = StompTestClient.connect(portB, alice, "alice-device-2");
             StompTestClient sameDevice = StompTestClient.connect(portB, alice, "alice-device-1")) {
            first.join(party.id);
            otherDevice.subscribe("/topic/party." + party.id);
            otherDevice.send(party.id, "join", Map.of());
            otherDevice.awaitError("HOST_ACTIVE_ELSEWHERE");

            // e.g. a second tab or a refresh on the same device takes over, and the old session is told
            assertThat(sameDevice.join(party.id).get("host")).isEqualTo(true);
            first.awaitEvent(party.id, "HOST_TAKEOVER");
            first.control(party.id, "START", null);
            first.awaitError("HOST_ACTIVE_ELSEWHERE");
        }
    }

    @Test
    void hostDisconnect_pausesViewers_thenEndsAfterGrace() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient viewer = StompTestClient.connect(portB, bob, "bob-device-1")) {
            StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
            host.join(party.id);
            viewer.join(party.id);
            host.control(party.id, "START", null);
            long startedAt = ((Number) viewer.awaitEvent(party.id, "START").get("serverTs")).longValue();
            Thread.sleep(1500);

            long closedAt = System.currentTimeMillis();
            host.close();
            Map<String, Object> away = viewer.awaitEvent(party.id, "HOST_AWAY");
            assertThat(away.get("status")).isEqualTo("HOST_DISCONNECTED");
            assertThat(away.get("playbackState")).isEqualTo("PAUSED");
            assertThat(away.get("deadline")).isNotNull();
            // Frozen where the host left, not where the video would be once the disconnect was handled
            // (that happens after the debounce, which would add >= 500ms here).
            assertThat(((Number) away.get("positionMs")).longValue())
                    .isBetween(closedAt - startedAt - 300, closedAt - startedAt + 300);

            Map<String, Object> ended = viewer.await("/topic/party." + party.id,
                    m -> "ENDED".equals(m.get("type")), Duration.ofSeconds(15));
            assertThat(ended.get("reason")).isEqualTo("HOST_TIMEOUT");
        }
    }

    @Test
    void hostReturningWithinGrace_resumesParty() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient viewer = StompTestClient.connect(portB, bob, "bob-device-1")) {
            StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
            host.join(party.id);
            viewer.join(party.id);
            host.control(party.id, "START", null);
            viewer.awaitEvent(party.id, "START");
            host.close();
            viewer.awaitEvent(party.id, "HOST_AWAY");

            try (StompTestClient back = StompTestClient.connect(portB, alice, "alice-device-1")) {
                back.join(party.id);
                Map<String, Object> hostBack = viewer.awaitEvent(party.id, "HOST_BACK");
                assertThat(hostBack.get("status")).isEqualTo("IN_PROGRESS");
                assertThat(hostBack.get("playbackState")).isEqualTo("PAUSED");
            }
        }
    }

    @Test
    void refreshDoesNotCountAsHostAway() throws Exception {
        Party party = createParty("vod-1");
        try (StompTestClient viewer = StompTestClient.connect(portB, bob, "bob-device-1")) {
            StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
            host.join(party.id);
            viewer.join(party.id);
            host.control(party.id, "START", null);
            viewer.awaitEvent(party.id, "START");
            host.close();
            try (StompTestClient refreshed = StompTestClient.connect(portA, alice, "alice-device-1")) {
                refreshed.join(party.id); // within the 500ms debounce used in tests
                Thread.sleep(3000);
                Map<String, Object> snap = viewer.join(party.id);
                assertThat(snap.get("status")).isEqualTo("IN_PROGRESS");
            }
        }
    }

    @Test
    void hostSessionThatVanishedWithoutAnEvent_isDetectedByTheScheduler() throws Exception {
        // e.g. the pod holding the host socket shut down before its debounce timer fired
        Party party = createParty("vod-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1");
             StompTestClient viewer = StompTestClient.connect(portB, bob, "bob-device-1")) {
            host.join(party.id);
            viewer.join(party.id);
            host.control(party.id, "START", null);
            viewer.awaitEvent(party.id, "START");
            Thread.sleep(1500);
            podA.getBean(org.springframework.jdbc.core.JdbcTemplate.class).update(
                    "update watch_parties set active_host_session_id = 'ghost-session' where id = ?",
                    UUID.fromString(party.id));
            Map<String, Object> away = viewer.awaitEvent(party.id, "HOST_AWAY");
            assertThat(away.get("status")).isEqualTo("HOST_DISCONNECTED");
            // When the session vanished is unknown, so the last reported position (no heartbeats here: 0) is
            // kept instead of extrapolating to the moment the scheduler noticed (>= 1.5s later).
            assertThat(((Number) away.get("positionMs")).longValue()).isLessThan(300);
        }
    }

    @Test
    void vodThatFinishesEndsTheParty() throws Exception {
        Party party = createParty("short-1");
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1")) {
            host.join(party.id);
            host.control(party.id, "START", null);
            Map<String, Object> ended = host.await("/topic/party." + party.id,
                    m -> "ENDED".equals(m.get("type")), Duration.ofSeconds(10));
            assertThat(ended.get("reason")).isEqualTo("VIDEO_FINISHED");
        }
    }

    // ------------------------------------------------------------------ Kafka elapsed_timestamp

    @Test
    void heartbeatsUpdateTimeElapsed_staleOrForeignOnesAreIgnored() throws Exception {
        Party party = createParty("vod-1");
        long version;
        try (StompTestClient host = StompTestClient.connect(portA, alice, "alice-device-1")) {
            host.join(party.id);
            host.control(party.id, "START", null);
            version = ((Number) host.awaitEvent(party.id, "START").get("stateVersion")).longValue();
        }
        WatchPartyRepository repo = podA.getBean(WatchPartyRepository.class);
        UUID id = UUID.fromString(party.id);
        KafkaTemplate<String, String> kafka = kafkaTemplate();

        // Host heartbeat for the current version: applied (by whichever pod owns the partition).
        kafka.send(Topics.ELAPSED_TIMESTAMP, party.id, Json.write(PartyEvent.heartbeat(party.id, 42_000,
                PlaybackState.PLAYING, version, Instant.now().toEpochMilli(), aliceId)));
        await().atMost(Duration.ofSeconds(10)).until(() -> repo.findById(id).orElseThrow().getTimeElapsedMs() == 42_000);

        // Older version (sent before a later PAUSE, say): ignored.
        kafka.send(Topics.ELAPSED_TIMESTAMP, party.id, Json.write(PartyEvent.heartbeat(party.id, 1_000,
                PlaybackState.PLAYING, version - 1, Instant.now().toEpochMilli(), aliceId)));
        // Not from the host: ignored.
        kafka.send(Topics.ELAPSED_TIMESTAMP, party.id, Json.write(PartyEvent.heartbeat(party.id, 2_000,
                PlaybackState.PLAYING, version, Instant.now().toEpochMilli(), UUID.randomUUID().toString())));
        // A valid one afterwards proves the two above were processed (same partition, in order).
        kafka.send(Topics.ELAPSED_TIMESTAMP, party.id, Json.write(PartyEvent.heartbeat(party.id, 50_000,
                PlaybackState.PLAYING, version, Instant.now().toEpochMilli(), aliceId)));
        await().atMost(Duration.ofSeconds(10)).until(() -> repo.findById(id).orElseThrow().getTimeElapsedMs() == 50_000);
    }

    // ------------------------------------------------------------------ helpers

    record Party(String id, String code) {
    }

    static Party createParty(String videoId) {
        Instant now = Instant.now();
        Http.Response res = Http.post(portA, "/api/watchParties", alice, Map.of(
                "videoId", videoId,
                "scheduledStartTime", now.toString(),
                "scheduledEndTime", now.plusSeconds(3600).toString(),
                "allowList", List.of("9000000002")));
        assertThat(res.status()).isEqualTo(201);
        String url = res.str("url");
        return new Party(res.str("id"), url.substring(url.lastIndexOf('/') + 1));
    }

    static String login(int port, String phone) {
        return Http.post(port, "/api/auth/login", null, Map.of("phoneNumber", phone)).str("token");
    }

    static ConfigurableApplicationContext startPod(String podId) {
        // Command-line args, because builder.properties() would be overridden by application.yml.
        return new SpringApplicationBuilder(WatchPartyApplication.class, StaticCatalogConfig.class).run(
                "--server.port=0",
                "--app.pod-id=" + podId,
                "--app.host-grace=" + GRACE,
                "--app.host-reconnect-debounce=500ms",
                "--app.lifecycle-interval-ms=1000",
                "--app.presence-refresh-ms=1000",
                "--app.presence-stale-after=4s",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers());
    }

    static int port(ConfigurableApplicationContext ctx) {
        return Integer.parseInt(ctx.getEnvironment().getProperty("local.server.port"));
    }

    @SuppressWarnings("unchecked")
    static KafkaTemplate<String, String> kafkaTemplate() {
        return podA.getBean(KafkaTemplate.class);
    }

    /** "latest" consumers miss events sent before they own partitions, so wait for the assignments. */
    static void awaitKafkaAssignments() {
        await().atMost(Duration.ofSeconds(60)).until(() -> {
            int persistPartitions = 0;
            for (ConfigurableApplicationContext ctx : List.of(podA, podB)) {
                for (MessageListenerContainer c : ctx.getBean(KafkaListenerEndpointRegistry.class).getListenerContainers()) {
                    int assigned = c.getAssignedPartitions() == null ? 0 : c.getAssignedPartitions().size();
                    if ("wp-persist".equals(c.getGroupId())) {
                        persistPartitions += assigned;
                    } else if (assigned < 3) {
                        return false;
                    }
                }
            }
            return persistPartitions == 3;
        });
    }
}
