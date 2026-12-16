package com.watchparty.service.it;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

/** Tiny JSON HTTP client that never throws on 4xx/5xx, so tests can assert on status codes. */
final class Http {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();

    record Response(int status, Map<String, Object> body) {
        String str(String key) {
            Object v = body.get(key);
            return v == null ? null : v.toString();
        }
    }

    private Http() {
    }

    static Response get(int port, String path, String token) {
        return send(HttpRequest.newBuilder(uri(port, path)).GET(), token);
    }

    static Response post(int port, String path, String token, Object body) {
        return send(HttpRequest.newBuilder(uri(port, path)).POST(json(body)), token);
    }

    static Response put(int port, String path, String token, Object body) {
        return send(HttpRequest.newBuilder(uri(port, path)).PUT(json(body)), token);
    }

    private static URI uri(int port, String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static HttpRequest.BodyPublisher json(Object body) {
        try {
            return HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Response send(HttpRequest.Builder builder, String token) {
        try {
            builder.header("Content-Type", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> res = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            Map<String, Object> body = res.body() == null || res.body().isBlank()
                    ? Map.of() : JSON.readValue(res.body(), Map.class);
            return new Response(res.statusCode(), body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
