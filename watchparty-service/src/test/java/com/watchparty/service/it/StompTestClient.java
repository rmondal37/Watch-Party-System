package com.watchparty.service.it;

import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** A browser stand-in: one STOMP session to one pod, recording every message per destination. */
final class StompTestClient implements AutoCloseable {
    private final StompSession session;
    private final Map<String, BlockingQueue<Map<String, Object>>> inbox = new ConcurrentHashMap<>();
    final BlockingQueue<String> errorFrames = new LinkedBlockingQueue<>();

    private StompTestClient(int port, String token, String deviceId) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        StompHeaders connect = new StompHeaders();
        connect.add("Authorization", "Bearer " + token);
        connect.add("deviceId", deviceId);
        this.session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connect,
                new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        errorFrames.add(String.valueOf(headers.getFirst("message")));
                    }

                    @Override
                    public Type getPayloadType(StompHeaders headers) {
                        return byte[].class;
                    }
                }).get(5, TimeUnit.SECONDS);
        subscribe("/user/queue/party");
        subscribe("/user/queue/errors");
    }

    /** Registers the device to the token's user (as the browser does after login), then connects. */
    static StompTestClient connect(int port, String token, String deviceId) throws Exception {
        int status = Http.post(port, "/api/devices", token, java.util.Map.of("deviceId", deviceId)).status();
        if (status != 204) {
            throw new IllegalStateException("Device registration failed: " + status);
        }
        return new StompTestClient(port, token, deviceId);
    }

    /** Connects without registering the device first. */
    static StompTestClient connectUnregistered(int port, String token, String deviceId) throws Exception {
        return new StompTestClient(port, token, deviceId);
    }

    void subscribe(String destination) {
        BlockingQueue<Map<String, Object>> queue = inbox.computeIfAbsent(destination, d -> new LinkedBlockingQueue<>());
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return Map.class;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.add((Map<String, Object>) payload);
            }
        });
    }

    /** Subscribes to the party topic and sends join; returns the snapshot. */
    Map<String, Object> join(String partyId) throws InterruptedException {
        subscribe("/topic/party." + partyId);
        send(partyId, "join", Map.of());
        return await("/user/queue/party", m -> true);
    }

    void send(String partyId, String command, Object body) {
        session.send("/app/party." + partyId + "." + command, body);
    }

    void control(String partyId, String action, Long positionMs) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("action", action);
        body.put("positionMs", positionMs);
        send(partyId, "control", body);
    }

    /** First message on {@code destination} matching {@code match}; earlier non-matching ones are dropped. */
    Map<String, Object> await(String destination, Predicate<Map<String, Object>> match) throws InterruptedException {
        return await(destination, match, Duration.ofSeconds(10));
    }

    Map<String, Object> await(String destination, Predicate<Map<String, Object>> match, Duration timeout)
            throws InterruptedException {
        BlockingQueue<Map<String, Object>> queue = inbox.computeIfAbsent(destination, d -> new LinkedBlockingQueue<>());
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            Map<String, Object> m = queue.poll(100, TimeUnit.MILLISECONDS);
            if (m != null && match.test(m)) {
                return m;
            }
        }
        throw new AssertionError("No matching message on " + destination + " within " + timeout);
    }

    Map<String, Object> awaitEvent(String partyId, String type) throws InterruptedException {
        return await("/topic/party." + partyId, m -> type.equals(m.get("type")));
    }

    Map<String, Object> awaitError(String code) throws InterruptedException {
        return await("/user/queue/errors", m -> code.equals(m.get("code")));
    }

    boolean isConnected() {
        return session.isConnected();
    }

    @Override
    public void close() {
        try {
            if (session.isConnected()) {
                session.disconnect();
            }
        } catch (RuntimeException e) {
            // the server may already have closed the socket (e.g. after an ERROR frame)
        }
    }
}
