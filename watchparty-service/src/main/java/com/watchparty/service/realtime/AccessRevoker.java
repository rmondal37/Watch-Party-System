package com.watchparty.service.realtime;

import com.watchparty.service.repo.WatchPartyRepository;
import com.watchparty.service.service.AccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Re-checks the allowList for this pod's subscribers of a party and closes the sockets of anyone who lost
 * access. Runs on every pod when a PRESENCE event for the party arrives (an allowList change publishes
 * one), so a removed invitee stops receiving party events wherever they are connected. Their reconnect is
 * then refused at SUBSCRIBE with NOT_INVITED, which the client shows as the "not invited" screen.
 */
@Component
public class AccessRevoker {
    private static final Logger log = LoggerFactory.getLogger(AccessRevoker.class);

    private final SessionRegistry sessions;
    private final WatchPartyRepository parties;
    private final AccessService access;

    public AccessRevoker(SessionRegistry sessions, WatchPartyRepository parties, AccessService access) {
        this.sessions = sessions;
        this.parties = parties;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public void recheck(UUID partyId) {
        Map<String, SessionRegistry.Subscription> local = sessions.subscribersOf(partyId);
        if (local.isEmpty()) {
            return;
        }
        parties.findById(partyId).ifPresent(party -> local.forEach((sessionId, sub) -> {
            if (!access.canAccess(party, sub.user())) {
                log.info("Closing session {} of user {}: removed from the invite list", sessionId, sub.user().userId());
                sessions.close(sessionId, "NOT_INVITED");
            }
        }));
    }
}
