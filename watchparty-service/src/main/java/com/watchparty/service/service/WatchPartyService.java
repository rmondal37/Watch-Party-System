package com.watchparty.service.service;

import com.watchparty.common.AuthUser;
import com.watchparty.common.Participant;
import com.watchparty.common.PartyStatus;
import com.watchparty.common.Video;
import com.watchparty.service.api.ApiException;
import com.watchparty.service.catalog.CatalogClient;
import com.watchparty.service.config.AppProperties;
import com.watchparty.service.domain.Link;
import com.watchparty.service.domain.WatchParty;
import com.watchparty.service.repo.LinkRepository;
import com.watchparty.service.repo.UserRepository;
import com.watchparty.service.repo.WatchPartyRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** REST-side use cases: create a party, resolve a share link, list parties, edit the allowList, metrics. */
@Service
public class WatchPartyService {
    /** Datetime pickers have minute granularity, so allow a start time slightly in the past. */
    private static final Duration START_SLACK = Duration.ofMinutes(2);
    private static final Duration MAX_LENGTH = Duration.ofHours(24);
    private static final int MAX_INVITES = 50;
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final int CODE_LENGTH = 8;

    private final WatchPartyRepository parties;
    private final LinkRepository links;
    private final UserRepository users;
    private final AccessService access;
    private final PresenceService presence;
    private final CatalogClient catalog;
    private final AppProperties props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public WatchPartyService(WatchPartyRepository parties, LinkRepository links, UserRepository users,
                             AccessService access, PresenceService presence, CatalogClient catalog,
                             AppProperties props, Clock clock) {
        this.parties = parties;
        this.links = links;
        this.users = users;
        this.access = access;
        this.presence = presence;
        this.catalog = catalog;
        this.props = props;
        this.clock = clock;
    }

    public record CreatePartyRequest(String videoId, Instant scheduledStartTime, Instant scheduledEndTime,
                                     List<String> allowList) {
    }

    /** HLD: {@code POST /watchParties -> url}. */
    public record CreatedParty(String id, String url) {
    }

    public record PartySummary(String id, String videoId, String videoTitle, String videoType, PartyStatus status,
                               boolean host, String creatorName, Instant scheduledStartTime,
                               Instant scheduledEndTime, String url, Set<String> allowList, String endedReason) {
    }

    public record LinkResolution(String watchPartyId, PartyStatus status, boolean host, String creatorName,
                                 String videoTitle, Instant scheduledStartTime, Instant scheduledEndTime) {
    }

    /** HLD: {@code GET /metrics/{watchPartyId} -> {count, []}} (live presence only for now). */
    public record Metrics(int count, List<Participant> participants) {
    }

    @Transactional
    public CreatedParty create(AuthUser user, CreatePartyRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        Instant now = clock.instant();
        if (req.videoId() == null || req.videoId().isBlank()) {
            errors.put("videoId", "Pick a video");
        } else if (catalog.find(req.videoId()).isEmpty()) {
            errors.put("videoId", "Unknown video");
        }
        if (req.scheduledStartTime() == null) {
            errors.put("scheduledStartTime", "Start time is required");
        } else if (req.scheduledStartTime().isBefore(now.minus(START_SLACK))) {
            errors.put("scheduledStartTime", "Start time is in the past");
        }
        if (req.scheduledEndTime() == null) {
            errors.put("scheduledEndTime", "End time is required");
        } else if (req.scheduledStartTime() != null) {
            if (!req.scheduledEndTime().isAfter(req.scheduledStartTime())) {
                errors.put("scheduledEndTime", "End time must be after the start time");
            } else if (Duration.between(req.scheduledStartTime(), req.scheduledEndTime()).compareTo(MAX_LENGTH) > 0) {
                errors.put("scheduledEndTime", "A watch party can last at most 24 hours");
            }
        }
        Set<String> allowList = normalizeAllowList(req.allowList(), errors);
        requireAnotherInvitee(allowList, user, errors);
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Please fix the highlighted fields",
                    errors);
        }

        WatchParty party = parties.save(new WatchParty(UUID.randomUUID(), UUID.fromString(user.userId()),
                req.videoId(), req.scheduledStartTime(), req.scheduledEndTime(), allowList, now));
        Link link = links.save(new Link(UUID.randomUUID(), newCode(), party.getId()));
        return new CreatedParty(party.getId().toString(), shareUrl(link.getUrl()));
    }

    @Transactional(readOnly = true)
    public List<PartySummary> listVisible(AuthUser user) {
        return parties.findVisibleTo(UUID.fromString(user.userId()), user.phoneNumber()).stream()
                .map(p -> summary(p, user))
                .toList();
    }

    @Transactional(readOnly = true)
    public PartySummary get(AuthUser user, UUID partyId) {
        WatchParty party = find(partyId);
        access.requireAccess(party, user);
        return summary(party, user);
    }

    @Transactional
    public PartySummary updateAllowList(AuthUser user, UUID partyId, List<String> allowList) {
        WatchParty party = parties.findByIdForUpdate(partyId)
                .orElseThrow(() -> ApiException.notFound("PARTY_NOT_FOUND", "Watch party not found"));
        access.requireCreator(party, user);
        if (party.getStatus() == PartyStatus.ENDED) {
            throw ApiException.gone("PARTY_ENDED", "This watch party has ended");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        Set<String> normalized = normalizeAllowList(allowList, errors);
        // Unlike create, an empty list is allowed here: the host may remove everyone after creating the party.
        normalized.remove(user.phoneNumber());
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Please fix the invite list", errors);
        }
        Set<String> removed = new LinkedHashSet<>(party.getAllowList());
        removed.removeAll(normalized);
        party.setAllowList(normalized);
        if (!removed.isEmpty()) {
            // Revoke live sessions too: without presence a session can no longer chat or react, and the PRESENCE
            // event makes every pod re-check its subscribers and close the sockets of removed users.
            Set<UUID> removedUsers = new LinkedHashSet<>();
            removed.forEach(phone -> users.findByPhoneNumber(phone).ifPresent(u -> {
                if (!party.isCreator(u.getId())) {
                    removedUsers.add(u.getId());
                }
            }));
            presence.removeUsers(partyId, removedUsers);
            presence.publishPresence(partyId);
        }
        return summary(party, user);
    }

    /**
     * HLD: {@code GET /{url}}. Order of checks matters: an unknown link is 404, an uninvited user gets
     * 403 (and learns nothing else about the party), an ended party is 410.
     */
    @Transactional(readOnly = true)
    public LinkResolution resolveLink(AuthUser user, String code) {
        Link link = links.findByUrl(code)
                .orElseThrow(() -> ApiException.notFound("LINK_NOT_FOUND", "This watch party link is not valid"));
        WatchParty party = find(link.getWatchPartyId());
        access.requireAccess(party, user);
        if (party.getStatus() == PartyStatus.ENDED) {
            throw ApiException.gone("PARTY_ENDED", "This watch party has ended");
        }
        return new LinkResolution(party.getId().toString(), party.getStatus(),
                party.isCreator(UUID.fromString(user.userId())), creatorName(party), videoTitle(party.getVideoId()),
                party.getScheduledStartTime(), party.getScheduledEndTime());
    }

    @Transactional(readOnly = true)
    public Metrics metrics(AuthUser user, UUID partyId) {
        WatchParty party = find(partyId);
        access.requireAccess(party, user);
        List<Participant> participants = presence.participants(partyId);
        return new Metrics(participants.size(), participants);
    }

    private WatchParty find(UUID partyId) {
        return parties.findById(partyId)
                .orElseThrow(() -> ApiException.notFound("PARTY_NOT_FOUND", "Watch party not found"));
    }

    /**
     * A new watch party needs at least one person besides the host (later edits may empty the list). The
     * host's own number does not count (the creator is always allowed), so it is dropped rather than stored.
     */
    private static void requireAnotherInvitee(Set<String> allowList, AuthUser host, Map<String, String> errors) {
        allowList.remove(host.phoneNumber());
        if (allowList.isEmpty() && !errors.containsKey("allowList")) {
            errors.put("allowList", "Invite at least one person other than yourself");
        }
    }

    private Set<String> normalizeAllowList(List<String> raw, Map<String, String> errors) {
        Set<String> result = new LinkedHashSet<>();
        if (raw == null) {
            return result;
        }
        if (raw.size() > MAX_INVITES) {
            errors.put("allowList", "At most " + MAX_INVITES + " invitees");
            return result;
        }
        for (String number : raw) {
            Optional<String> normalized = PhoneNumbers.normalize(number);
            if (normalized.isEmpty()) {
                errors.put("allowList", "Invalid phone number: " + number);
                return result;
            }
            result.add(normalized.get());
        }
        return result;
    }

    private PartySummary summary(WatchParty p, AuthUser user) {
        boolean host = p.isCreator(UUID.fromString(user.userId()));
        Optional<Video> video = safeVideo(p.getVideoId());
        String url = links.findFirstByWatchPartyId(p.getId()).map(l -> shareUrl(l.getUrl())).orElse(null);
        return new PartySummary(p.getId().toString(), p.getVideoId(), video.map(Video::title).orElse(p.getVideoId()),
                video.map(v -> v.type().name()).orElse(null), p.getStatus(), host, creatorName(p),
                p.getScheduledStartTime(), p.getScheduledEndTime(), url,
                host ? new LinkedHashSet<>(p.getAllowList()) : null, p.getEndedReason());
    }

    private String creatorName(WatchParty p) {
        return users.findById(p.getCreatorId()).map(u -> u.getName()).orElse("Host");
    }

    private String videoTitle(String videoId) {
        return safeVideo(videoId).map(Video::title).orElse(videoId);
    }

    private Optional<Video> safeVideo(String videoId) {
        try {
            return catalog.find(videoId);
        } catch (ApiException catalogDown) {
            return Optional.empty();
        }
    }

    private String shareUrl(String code) {
        return props.frontendBaseUrl() + "/w/" + code;
    }

    private String newCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder sb = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) {
                sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            if (!links.existsByUrl(sb.toString())) {
                return sb.toString();
            }
        }
        throw new IllegalStateException("could not generate a unique link code");
    }
}
