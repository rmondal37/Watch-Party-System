package com.watchparty.service.service;

import com.watchparty.common.AuthUser;
import com.watchparty.service.api.ApiException;
import com.watchparty.service.domain.WatchParty;
import com.watchparty.service.repo.WatchPartyRepository;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** The allowList rule, used by REST, the WebSocket SUBSCRIBE check and the message handlers. */
@Service
public class AccessService {
    private final WatchPartyRepository parties;

    public AccessService(WatchPartyRepository parties) {
        this.parties = parties;
    }

    /** The creator is always allowed; anyone else must have their phone number on the allowList. */
    public boolean canAccess(WatchParty party, AuthUser user) {
        UUID userId = UUID.fromString(user.userId());
        return party.isCreator(userId) || parties.isOnAllowList(party.getId(), user.phoneNumber());
    }

    public void requireAccess(WatchParty party, AuthUser user) {
        if (!canAccess(party, user)) {
            throw ApiException.forbidden("NOT_INVITED", "Your phone number is not on this watch party's invite list");
        }
    }

    public void requireCreator(WatchParty party, AuthUser user) {
        if (!party.isCreator(UUID.fromString(user.userId()))) {
            throw ApiException.forbidden("NOT_HOST", "Only the host can do this");
        }
    }
}
