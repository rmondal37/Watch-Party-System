package com.watchparty.streaming;

import com.watchparty.common.AuthTokens;
import com.watchparty.common.AuthUser;
import com.watchparty.common.Json;
import com.watchparty.common.PartyEvent;
import com.watchparty.common.PartyEventType;
import com.watchparty.common.Topics;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = HeartbeatController.class, properties = "app.auth-secret=test-secret")
class HeartbeatControllerTest {
    private static final String PARTY = "11111111-2222-3333-4444-555555555555";

    @Autowired
    MockMvc mvc;
    @Autowired
    AuthTokens tokens;
    @MockitoBean
    KafkaTemplate<String, String> kafka;

    @Test
    void publishesHeartbeatKeyedByPartyWithSenderAndServerTime() throws Exception {
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(new SendResult<>(null, null)));
        String token = tokens.issue(new AuthUser("alice-id", "9000000001", "Alice"));

        mvc.perform(post("/api/stream/heartbeat").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"watchPartyId\":\"" + PARTY + "\",\"positionMs\":42000,"
                                + "\"playbackState\":\"PLAYING\",\"stateVersion\":3}"))
                .andExpect(status().isAccepted());

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq(Topics.ELAPSED_TIMESTAMP), eq(PARTY), json.capture());
        PartyEvent event = Json.read(json.getValue(), PartyEvent.class);
        assertThat(event.type()).isEqualTo(PartyEventType.HEARTBEAT);
        assertThat(event.positionMs()).isEqualTo(42_000);
        assertThat(event.stateVersion()).isEqualTo(3);
        assertThat(event.senderUserId()).isEqualTo("alice-id");
        assertThat(event.serverTs()).isNotNull();
    }

    @Test
    void rejectsAnonymousAndMalformedHeartbeats() throws Exception {
        mvc.perform(post("/api/stream/heartbeat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"watchPartyId\":\"" + PARTY + "\",\"positionMs\":1,\"playbackState\":\"PLAYING\",\"stateVersion\":1}"))
                .andExpect(status().isUnauthorized());
        String token = tokens.issue(new AuthUser("alice-id", "9000000001", "Alice"));
        mvc.perform(post("/api/stream/heartbeat").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"watchPartyId\":\"not-a-uuid\",\"positionMs\":-5}"))
                .andExpect(status().isBadRequest());
        verify(kafka, never()).send(anyString(), anyString(), any());
    }
}
