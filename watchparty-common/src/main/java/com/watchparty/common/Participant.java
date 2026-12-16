package com.watchparty.common;

/** A connected user. {@code devices} counts their open sessions, so multi-device users appear once. */
public record Participant(String userId, String name, boolean host, int devices) {
}
