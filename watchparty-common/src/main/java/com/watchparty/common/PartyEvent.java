package com.watchparty.common;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One entry of a party's playback timeline on the {@code elapsed_timestamp} topic.
 * The same JSON is forwarded unchanged to browsers on {@code /topic/party.{id}}; its {@code type} values
 * never overlap with {@link ChatEventType}, so the browser can tell the two apart by {@code type}.
 *
 * @param stateVersion version of the party state this event belongs to. Every state change
 *                     (START/PLAY/PAUSE/SEEK/HOST_AWAY/HOST_BACK/ENDED) bumps it; heartbeats carry the
 *                     version the host last saw, so stale heartbeats can be detected and dropped.
 * @param serverTs     server clock (epoch ms) at which {@code positionMs} was true.
 * @param senderUserId user who caused the event (heartbeats are only applied if this is the host).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PartyEvent(
        PartyEventType type,
        String watchPartyId,
        Long positionMs,
        PlaybackState playbackState,
        PartyStatus status,
        Long stateVersion,
        Long serverTs,
        Long deadline,
        String reason,
        String activeHostSessionId,
        String senderUserId) {

    public static PartyEvent heartbeat(String partyId, long positionMs, PlaybackState state, long stateVersion,
                                       long serverTs, String senderUserId) {
        return new PartyEvent(PartyEventType.HEARTBEAT, partyId, positionMs, state, null, stateVersion, serverTs,
                null, null, null, senderUserId);
    }
}
