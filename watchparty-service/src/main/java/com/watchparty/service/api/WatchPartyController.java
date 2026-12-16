package com.watchparty.service.api;

import com.watchparty.common.AuthUser;
import com.watchparty.service.service.WatchPartyService;
import com.watchparty.service.service.WatchPartyService.CreatePartyRequest;
import com.watchparty.service.service.WatchPartyService.CreatedParty;
import com.watchparty.service.service.WatchPartyService.LinkResolution;
import com.watchparty.service.service.WatchPartyService.Metrics;
import com.watchparty.service.service.WatchPartyService.PartySummary;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The three HLD APIs plus a few helpers the UI needs. */
@RestController
public class WatchPartyController {
    private final WatchPartyService service;

    public WatchPartyController(WatchPartyService service) {
        this.service = service;
    }

    public record AllowListRequest(List<String> allowList) {
    }

    /** HLD: POST /watchParties -> url. creator_id comes from the auth token, not the body. */
    @PostMapping("/api/watchParties")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedParty create(AuthUser user, @RequestBody CreatePartyRequest req) {
        return service.create(user, req);
    }

    /** HLD: GET /{url}. Resolves a share link: 404 unknown, 403 not invited, 410 ended. */
    @GetMapping("/api/links/{url}")
    public LinkResolution resolve(AuthUser user, @PathVariable("url") String url) {
        return service.resolveLink(user, url);
    }

    /** HLD: GET /metrics/{watchPartyId} -> {count, []}. */
    @GetMapping("/api/metrics/{watchPartyId}")
    public Metrics metrics(AuthUser user, @PathVariable UUID watchPartyId) {
        return service.metrics(user, watchPartyId);
    }

    @GetMapping("/api/watchParties")
    public List<PartySummary> mine(AuthUser user) {
        return service.listVisible(user);
    }

    @GetMapping("/api/watchParties/{id}")
    public PartySummary get(AuthUser user, @PathVariable UUID id) {
        return service.get(user, id);
    }

    /** Host adds or removes invitees later. */
    @PutMapping("/api/watchParties/{id}/allowList")
    public PartySummary updateAllowList(AuthUser user, @PathVariable UUID id, @RequestBody AllowListRequest req) {
        return service.updateAllowList(user, id, req.allowList());
    }
}
