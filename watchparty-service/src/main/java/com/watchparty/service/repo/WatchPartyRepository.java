package com.watchparty.service.repo;

import com.watchparty.common.PartyStatus;
import com.watchparty.common.PlaybackState;
import com.watchparty.service.domain.WatchParty;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WatchPartyRepository extends JpaRepository<WatchParty, UUID> {

    /** Row lock: every state transition goes through this, so pods never race on the same party. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from WatchParty p where p.id = :id")
    Optional<WatchParty> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = "select count(*) > 0 from watch_party_allow_list where watch_party_id = :id and phone_number = :phone",
            nativeQuery = true)
    boolean isOnAllowList(@Param("id") UUID id, @Param("phone") String phone);

    @Query("select distinct p from WatchParty p left join p.allowList a "
            + "where p.creatorId = :userId or a = :phone order by p.scheduledStartTime desc")
    List<WatchParty> findVisibleTo(@Param("userId") UUID userId, @Param("phone") String phone);

    /**
     * Applies a host heartbeat only if it belongs to the current state: same version, same playback
     * state, sent by the creator, and newer than what is stored. Returns the number of rows updated.
     */
    @Modifying
    @Query(value = """
            update watch_parties
               set time_elapsed_ms = :positionMs, state_updated_at = :ts
             where id = :id
               and version = :version
               and status = 'IN_PROGRESS'
               and playback_state = :state
               and creator_id = :senderId
               and state_updated_at < :ts
            """, nativeQuery = true)
    int applyHeartbeat(@Param("id") UUID id, @Param("positionMs") long positionMs, @Param("ts") Instant ts,
                       @Param("version") long version, @Param("state") String state, @Param("senderId") UUID senderId);

    @Query("select p.id from WatchParty p where p.status = :status and p.hostDisconnectedAt < :before")
    List<UUID> findHostDisconnectedBefore(@Param("status") PartyStatus status, @Param("before") Instant before);

    @Query("select p.id from WatchParty p where p.status <> com.watchparty.common.PartyStatus.ENDED "
            + "and p.scheduledEndTime < :now")
    List<UUID> findPastScheduledEnd(@Param("now") Instant now);

    List<WatchParty> findByStatus(PartyStatus status);

    List<WatchParty> findByStatusAndPlaybackState(PartyStatus status, PlaybackState playbackState);
}
