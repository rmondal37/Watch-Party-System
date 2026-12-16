package com.watchparty.service.config;

import com.watchparty.common.AuthTokens;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;

@Configuration
public class CoreConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Runs @Scheduled jobs and the host-disconnect debounce. */
    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("wp-scheduler-");
        return scheduler;
    }

    @Bean
    public AuthTokens authTokens(AppProperties props, Clock clock) {
        return new AuthTokens(props.authSecret(), props.tokenTtl(), clock);
    }
}
