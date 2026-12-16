package com.watchparty.service.repo;

import com.watchparty.service.domain.PartyPresence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PresenceRepository extends JpaRepository<PartyPresence, String> {

    boolean existsBySessionIdAndLastSeenAfter(String sessionId, Instant after);

    boolean existsBySessionIdAndWatchPartyId(String sessionId, UUID watchPartyId);

    List<PartyPresence> findByLastSeenBefore(Instant before);

    @Modifying
    @Query("update PartyPresence p set p.lastSeen = :now where p.podId = :podId and p.sessionId in :sessionIds")
    int touchSessions(@Param("podId") String podId, @Param("sessionIds") Collection<String> sessionIds,
                      @Param("now") Instant now);

    List<PartyPresence> findByWatchPartyId(UUID watchPartyId);

    List<PartyPresence> findByPodId(String podId);

    /** One row per connected user: [userId, name, isHost, deviceCount]. */
    @Query(value = """
            select cast(p.user_id as varchar), u.name, bool_or(p.is_host), count(*)
              from party_presence p
              join users u on u.id = p.user_id
             where p.watch_party_id = :partyId and p.last_seen > :since
             group by p.user_id, u.name
             order by bool_or(p.is_host) desc, u.name
            """, nativeQuery = true)
    List<Object[]> participants(@Param("partyId") UUID partyId, @Param("since") Instant since);
}
