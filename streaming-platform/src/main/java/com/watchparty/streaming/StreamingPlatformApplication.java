package com.watchparty.streaming;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;

import java.time.Clock;
import java.time.Duration;

@SpringBootApplication
public class StreamingPlatformApplication {
    public static void main(String[] args) {
        SpringApplication.run(StreamingPlatformApplication.class, args);
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Only verifies tokens (issued by WatchParty Service); the TTL is irrelevant here. */
    @Bean
    public AuthTokens authTokens(@Value("${app.auth-secret}") String secret, Clock clock) {
        return new AuthTokens(secret, Duration.ofHours(12), clock);
    }

    @Bean
    public NewTopic elapsedTimestampTopic() {
        return TopicBuilder.name(Topics.ELAPSED_TIMESTAMP).partitions(3).replicas(1).build();
    }
}
