package com.watchparty.service.realtime;

import com.watchparty.service.api.ApiException;
import com.watchparty.service.service.ChatService;
import com.watchparty.service.service.ControlCommand;
import com.watchparty.service.service.PartyStateService;
import com.watchparty.service.service.Snapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Clock;
import java.util.UUID;

/**
 * WebSocket commands. Replies with {@code broadcast = false} go to the calling session only, so a user
 * with several devices does not get another device's snapshot or errors.
 */
@Controller
public class PartyMessageController {
    private static final Logger log = LoggerFactory.getLogger(PartyMessageController.class);

    private final PartyStateService state;
    private final ChatService chat;
    private final Clock clock;

    public PartyMessageController(PartyStateService state, ChatService chat, Clock clock) {
        this.state = state;
        this.chat = chat;
        this.clock = clock;
    }

    public record ChatCommand(String text) {
    }

    public record ReactionCommand(String emoji) {
    }

    public record PingCommand(Long clientTs) {
    }

    public record Pong(Long clientTs, long serverTs) {
    }

    public record ErrorMessage(String code, String message) {
    }

    @MessageMapping("/party.{partyId}.join")
    @SendToUser(destinations = "/queue/party", broadcast = false)
    public Snapshot join(@DestinationVariable UUID partyId, Principal principal,
                         @Header("simpSessionId") String sessionId) {
        StompPrincipal p = (StompPrincipal) principal;
        return state.join(partyId, p.user(), p.deviceId(), sessionId);
    }

    @MessageMapping("/party.{partyId}.control")
    public void control(@DestinationVariable UUID partyId, @Payload ControlCommand command, Principal principal,
                        @Header("simpSessionId") String sessionId) {
        state.control(partyId, ((StompPrincipal) principal).user(), sessionId, command);
    }

    @MessageMapping("/party.{partyId}.chat")
    public void chat(@DestinationVariable UUID partyId, @Payload ChatCommand command, Principal principal,
                     @Header("simpSessionId") String sessionId) {
        chat.chat(partyId, ((StompPrincipal) principal).user(), sessionId, command.text());
    }

    @MessageMapping("/party.{partyId}.reaction")
    public void reaction(@DestinationVariable UUID partyId, @Payload ReactionCommand command, Principal principal,
                         @Header("simpSessionId") String sessionId) {
        chat.react(partyId, ((StompPrincipal) principal).user(), sessionId, command.emoji());
    }

    /** Clock sync: the browser estimates its offset to the server clock from these round trips. */
    @MessageMapping("/party.{partyId}.ping")
    @SendToUser(destinations = "/queue/pong", broadcast = false)
    public Pong ping(@Payload PingCommand command) {
        return new Pong(command.clientTs(), clock.millis());
    }

    @MessageExceptionHandler(ApiException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage onApiError(ApiException e) {
        return new ErrorMessage(e.getCode(), e.getMessage());
    }

    @MessageExceptionHandler({MessagingException.class, IllegalArgumentException.class})
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorMessage onBadMessage(Exception e) {
        log.debug("Bad WebSocket message: {}", e.getMessage());
        return new ErrorMessage("BAD_REQUEST", "Malformed message");
    }
}
