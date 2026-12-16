package com.watchparty.service.realtime;

import com.watchparty.service.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * HLD arrow "User -> WatchParty Service": STOMP over a plain WebSocket at {@code /ws}.
 * <ul>
 *   <li>{@code /topic/party.{id}}: party-wide events (playback, presence, chat, reactions)</li>
 *   <li>{@code /user/queue/party|errors|pong}: replies to one session only</li>
 *   <li>{@code /app/party.{id}.join|control|chat|reaction|ping}: client commands</li>
 * </ul>
 * The broker is in-memory per pod; cross-pod delivery goes through Kafka ({@code kafka.BroadcastConsumer}).
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final StompAuthInterceptor authInterceptor;
    private final AppProperties props;
    private final SessionRegistry sessions;

    public WebSocketConfig(StompAuthInterceptor authInterceptor, AppProperties props, SessionRegistry sessions) {
        this.authInterceptor = authInterceptor;
        this.props = props;
        this.sessions = sessions;
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.addDecoratorFactory(sessions);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOriginPatterns(props.wsAllowedOrigins().split(","));
        registry.setErrorHandler(new ReadableErrorHandler());
    }

    /** Puts our "CODE: message" text in the STOMP ERROR frame instead of Spring's generic wrapper text. */
    static class ReadableErrorHandler extends StompSubProtocolErrorHandler {
        @Override
        public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
            Throwable root = NestedExceptionUtils.getMostSpecificCause(ex);
            return super.handleClientMessageProcessingError(clientMessage, new MessagingException(root.getMessage()));
        }
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // STOMP heartbeats (10s) detect sockets that died without a close frame.
        registry.enableSimpleBroker("/topic", "/queue")
                .setHeartbeatValue(new long[]{10_000, 10_000})
                .setTaskScheduler(wsHeartbeatScheduler());
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    @Bean
    public ThreadPoolTaskScheduler wsHeartbeatScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("ws-heartbeat-");
        return scheduler;
    }
}
