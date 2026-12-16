package com.watchparty.service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String podId,
        String authSecret,
        Duration tokenTtl,
        String frontendBaseUrl,
        String streamingPlatformUrl,
        Duration hostGrace,
        Duration hostReconnectDebounce,
        Duration presenceStaleAfter,
        String wsAllowedOrigins) {
}
