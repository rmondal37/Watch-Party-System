package com.watchparty.service.kafka;

import com.watchparty.common.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Creates the topics on startup if they do not exist (idempotent). */
@Configuration
public class KafkaTopicsConfig {

    @Bean
    public NewTopic elapsedTimestampTopic() {
        return TopicBuilder.name(Topics.ELAPSED_TIMESTAMP).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic partyChatTopic() {
        // Chat is ephemeral: keep it in Kafka for one minute only, never in the database.
        return TopicBuilder.name(Topics.PARTY_CHAT).partitions(3).replicas(1)
                .config("retention.ms", "60000").build();
    }
}
