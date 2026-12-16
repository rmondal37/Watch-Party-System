package com.watchparty.common;

/** Identity carried inside the mock auth token. */
public record AuthUser(String userId, String phoneNumber, String name) {
}
