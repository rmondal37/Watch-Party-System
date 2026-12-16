package com.watchparty.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Ephemeral social event on the {@code party_chat} topic. Never persisted in the database. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatEvent(
        ChatEventType type,
        String id,
        String watchPartyId,
        String userId,
        String name,
        String text,
        String emoji,
        List<Participant> participants,
        Long serverTs) {
}
