# Watch Party System: Implementation Plan

## Context
This is an assignment to build a synchronized watch-party feature for JioStar-style content: create a party, invite people by phone number and a share link, play in sync under host control, chat and react, support VOD and live, handle late joiners, stay consistent across a user's devices, and survive host disconnects.

You'll be graded on two things:
1. **How closely the build follows your HLD.** That means the entities, the 3 APIs, and the diagram: Client → API Gateway → WatchParty Service / WatchParty Streaming Platform → Kafka `elapsed_timestamp` → WatchParty Service, with the User talking to WatchParty Service directly.
2. **How easily you can review and verify it.**

The working directory `/Users/rishavmondal/Documents/watch-party-system` is empty. Local toolchain: Java 21, Node 24 and Docker. Maven is not installed, so we use the Maven wrapper.

**Decisions already made (with you):**
- Infra runs in Docker Compose: Kafka (KRaft) and Postgres.
- Login is a mock phone login with no OTP.
- Real-time traffic uses **WebSockets, not WebRTC**.
- WatchParty gets **`playback_state` + `state_updated_at`**.
- `creator_id` comes from the auth token.
- Authorization happens **on the server and in the UI**.
- VOD: host-only play/pause/seek. LIVE: host play/pause only, nobody seeks, and everyone else sits at the live edge.
- The host presses Start, and the party auto-ends at `scheduled_end_time`.
- The **host uses one device**. Non-hosts may use many.
- The assumptions in §4 are accepted.

**Deliverables besides code:**
- `docs/PLAN.md`: this plan, persisted in the repo.
- `README.md`: local setup, the demo script and a review guide.

---

## 1. Mapping to your HLD (kept as drawn)

| HLD box / arrow | Implementation |
|---|---|
| Client | `frontend/`: React + Vite + TypeScript SPA |
| API Gateway | `api-gateway/`: Spring Cloud Gateway (port 8080). Routes `/api/watchParties/**`, `/api/links/**`, `/api/metrics/**`, `/api/auth/**`, `/api/devices/**` → WatchParty Service and `/api/stream/**` → Streaming Platform. Handles CORS. |
| WatchParty Service | `watchparty-service/`: Spring Boot, JPA + Postgres + Flyway, STOMP WebSocket, Kafka producer and consumer. **Runs as 2 pods locally** (ports 8081 and 8083) to show multi-pod correctness. |
| WatchParty Streaming Platform | `streaming-platform/` (port 8082): owns the video catalog (mock JioStar videos), receives playback heartbeats from the host player, and publishes them to Kafka |
| Kafka `elapsed_timestamp` | Topic `elapsed_timestamp`, key = `watchPartyId`. It carries **both** heartbeats and playback-state changes (see §3). It is consumed by every WatchParty Service pod. |
| User → WatchParty Service (direct arrow) | WebSocket (STOMP) at `ws://<pod>/ws`, which bypasses the gateway as drawn |

**Entities:**
- **User**: `userId`, `phoneNumber`, `name`, `imageUrl?`
- **Device**: `deviceId`, `userId`
- **WatchParty**: `id`, `allowList` (table `watch_party_allow_list`), `creator_id`, `video_id`, `time_elapsed`, `scheduled_start_time`, `scheduled_end_time`. ★ It also gains `playback_state`, `state_updated_at`, `status`, `host_disconnected_at`, `active_host_device_id` and `version`.
- **Link**: `id`, `url` (8-char code), `watchPartyId`
- **Video(?)**: a catalog record in Streaming Platform with `id`, `title`, `url`, `type` (VOD/LIVE) and `durationSec`

**APIs (as in your image, prefixed `/api`):**
- `POST /api/watchParties` → `{ id, url }`
- `GET /api/metrics/{watchPartyId}` → `{ count, participants[] }`. This is a minimal stub from presence; metrics are out of scope.
- `GET /api/links/{url}` resolves a link to a party. It returns 404 for an unknown link, 403 if your phone is not on the allowList, and 410 if the party has ended. The SPA route `/w/{url}` calls it.

---

## 2. Status lifecycle (★ added)

`status` is the **party's** lifecycle. `playback_state` (PLAYING/PAUSED) is the **video's** state *inside* an in-progress party. They are separate fields: only `IN_PROGRESS` can be PLAYING. (The status is called `IN_PROGRESS`, not `LIVE`, so it isn't confused with LIVE content.)

```
             host START                 host's socket drops
SCHEDULED ─────────────► IN_PROGRESS ─────────────────────► HOST_DISCONNECTED
    │                        ▲   │                               │      │
    │                        │   └──── host reconnects ◄─────────┘      │
    │                        │         (back to IN_PROGRESS, PAUSED)    │
    │ end time passed        │ host END / end time / VOD finished       │ grace expired /
    ▼                        ▼                                          ▼ end time passed
  ENDED ◄───────────────────────────────────────────────────────────────┘
```

| Status | Entered when | What clients see | What the server allows |
|---|---|---|---|
| `SCHEDULED` | Party created | Lobby: countdown to `scheduled_start_time` and the participant list. The host has a **Start** button. | Join and chat. Only host START (an early start is allowed). |
| `IN_PROGRESS` | Host START, or host reconnects within grace | Player. The host gets controls; viewers get none. | Host PLAY/PAUSE/SEEK (no SEEK for LIVE), END. Late joins compute their position. |
| `HOST_DISCONNECTED` | The host's only session drops while IN_PROGRESS. `playback_state` is forced to PAUSED, `time_elapsed` is frozen, and `host_disconnected_at` is set. | Video paused, with an overlay: "Host disconnected, party ends in 0:47". | No playback control. The host's reconnect restores IN_PROGRESS (still PAUSED; the host presses Play). |
| `ENDED` | Host END · grace expired · `scheduled_end_time` reached · VOD finished · never started by the end time | The "Watch party has ended" screen. The link returns 410. | Nothing. WebSocket joins are refused. |

**Who triggers which transition:**
- **Control commands** come from the host over the WebSocket.
- **Disconnects** come from `SessionDisconnectEvent` and STOMP heartbeats.
- **Timed transitions** are run by `LifecycleScheduler`, every 5s on every pod. It uses an idempotent conditional `UPDATE … WHERE status=… AND deadline<now()`, so only one pod wins.

Every transition bumps `version` (optimistic lock) and is published to Kafka (§3), so all pods and clients learn about it.

---

## 3. Kafka and multi-pod correctness (answers "does it still work with several pods?")

**The problem:** with N pods, the host's WebSocket is on pod A and viewers are spread over pods A, B and C. If pod A only broadcast a PAUSE to its own sockets, viewers on B and C would never see it. Anything that must reach every participant has to go through a shared bus.

**The decision:** **both `elapsed_timestamp` and playback-state changes go through Kafka**, on your existing `elapsed_timestamp` topic. Party-lifecycle changes go on it too. That makes the topic the single ordered stream of a party's playback timeline.

**Event shape:**
```
PartyEvent { watchPartyId, type: HEARTBEAT|START|PLAY|PAUSE|SEEK|HOST_AWAY|HOST_BACK|ENDED,
             positionMs, playbackState, stateVersion, serverTs, deadline? }
```

**Flows:**
- **Heartbeat (your diagram's path).** The host player sends `POST /api/stream/heartbeat {watchPartyId, positionMs, playbackState, stateVersion}` to Streaming Platform every 3s. Streaming Platform produces a `HEARTBEAT`.
- **Control (play, pause, seek).** The host sends it over the WebSocket to its pod. That pod authorizes it (host only, right status, no SEEK on LIVE), **writes the DB synchronously** (`playback_state`, `time_elapsed`, `state_updated_at`, `version+1`), then produces the event. Writing first means a late joiner on any pod reads the correct state straight from the DB.
- **Two consumer groups on every pod:**
  - `wp-persist` is a *shared* group, so each partition is handled by one pod. It applies HEARTBEATs to the DB (`time_elapsed`, `state_updated_at`) **only if `stateVersion == current version`**. A heartbeat produced before a PAUSE that arrives after it is therefore dropped and can't flip the state back.
  - `wp-broadcast-{podId}` is a *unique group per pod*, so every pod receives every event. Each pod forwards events to its local WebSocket sessions in that party: PLAYBACK for control events, SYNC (drift correction) for heartbeats, and HOST_AWAY, HOST_BACK or PARTY_ENDED.
- **Ordering:** key = `watchPartyId`, so all of one party's events stay in order on one partition.
- **Latency:** a local Kafka adds roughly 5–20ms, which is fine for play/pause. The host's own UI applies its action immediately.

**Other state that would break with several pods, and how it's handled without adding Redis:**

| Concern | Solution |
|---|---|
| Chat and reactions must reach users on other pods | Topic `party_chat` with a per-pod group, `auto.offset.reset=latest` and 1-minute retention. Nothing goes into the DB, so it stays ephemeral (it sits briefly in Kafka only). |
| Presence (participant list, unique users) | Table `party_presence(sessionId, podId, partyId, userId, deviceId, lastSeen)`. Each pod writes its own sessions and refreshes `lastSeen` every 10s. Rows go stale after 30s, which covers a pod crash. PRESENCE events fan out via `party_chat`. |
| Host is limited to one device | `active_host_device_id` is set with a conditional UPDATE on the party row. A different device is rejected with `HOST_ACTIVE_ELSEWHERE`. The same deviceId reconnecting (refresh or blip) takes over. A disconnect from a session that was already replaced is ignored. |
| Host-disconnect timer | It lives in the DB (`host_disconnected_at`), not in memory. Any pod's scheduler can end the party, and the conditional UPDATE makes it idempotent. |
| Pod dies holding the host's socket | Its presence rows go stale → the scheduler marks HOST_DISCONNECTED → normal grace flow. |

**If Kafka is down:** control writes still hit the DB, and viewers on the *same* pod are told directly as a fallback. Late joiners still get the correct state from the DB. Viewers on other pods resync when Kafka returns, because the persisted state version is newer.

---

## 4. Accepted assumptions
- **Host pausing a live stream** pauses everyone. On resume, everyone jumps to the live edge.
- **Non-host on several devices:** every device plays in sync, and the user counts once in the participant list. Chat shows on all of their devices.
- **Host-disconnect grace period** is configurable and defaults to 60s. On a successful reconnect the party is restored paused.
- **The creator is implicitly allowed.** A VOD reaching its end ends the party.
- **"Live" is simulated** with a looping sample video: virtual live edge = `(now − liveStartedAt) mod duration`, with no seeking. VOD uses public Google sample MP4s, which need internet. You can also drop MP4 files into `frontend/public/videos`.
- **Invitations happen by link.** The allowList is the source of truth. The host can add numbers later with `PUT /api/watchParties/{id}/allowList`.

---

## 5. Project layout
```
watch-party-system/
  README.md  docs/PLAN.md
  docker-compose.yml          # postgres:16, apache/kafka (KRaft), kafka-ui (localhost:8090)
  pom.xml + mvnw              # Maven multi-module (Spring Boot 3.x, Java 21)
  api-gateway/
  streaming-platform/         # VideoCatalog, HeartbeatController, PartyEventProducer
  watchparty-service/
    domain/    User, Device, WatchParty, Link, PlaybackState, PartyStatus, PartyPresence
    api/       AuthController, DeviceController, WatchPartyController, LinkController, MetricsController
    service/   WatchPartyService, AccessService, PlaybackService (position math), HostPresenceService, LifecycleScheduler
    realtime/  WebSocketConfig, StompAuthInterceptor, PartyMessageController, PresenceRegistry, SessionEventsListener
    kafka/     PartyEventProducer, PersistConsumer (wp-persist), BroadcastConsumer (wp-broadcast-{podId}), ChatConsumer
    resources/db/migration/V1__init.sql, V2__seed.sql
  frontend/   src/api, src/sync (pure functions), src/pages (Login, Home, PartyPage), src/components (HostPlayer, ViewerPlayer, Lobby, ChatPanel, ReactionBar, ParticipantList, HostAwayOverlay, ErrorScreen)
  e2e/        # Playwright, separate browser contexts
  scripts/    start-infra.sh, start-all.sh (2 watchparty pods + gateway + streaming + frontend), stop-all.sh
```

## 6. Backend details
- **Auth (mock):** `POST /api/auth/login {phoneNumber, name}` upserts the User and returns an HMAC-signed token. A REST filter checks it, and the STOMP CONNECT interceptor checks it on the WebSocket. Seeded users: Alice `9000000001` (host), Bob `9000000002`, Carol `9000000003` (not invited).
- **Device:** the client creates a `deviceId` in localStorage and calls `POST /api/devices` after login. STOMP CONNECT sends `deviceId`.
- **Create party:** the server validates the video (REST call to Streaming Platform), that start is not in the past, that end is after start, and the phone number format. It creates the WatchParty (SCHEDULED) and a Link. The response is `{id, url: "http://localhost:5173/w/{code}"}`.
- **WebSocket:**
  - SUBSCRIBE `/topic/party.{id}` is checked against the allowList and the party status.
  - `/app/party.{id}.join` returns a snapshot to `/user/queue/party`: status, playbackState, timeElapsed, stateUpdatedAt, serverTime, video, participants, isHost and deadline.
  - `/app/party.{id}.control {START|PLAY|PAUSE|SEEK|END, positionMs}` is host-only, checked on the server.
  - `/app/party.{id}.chat` (max 500 chars, rate-limited) and `.reaction` (from an emoji whitelist).
  - Errors go to `/user/queue/errors`.
  - STOMP heartbeats run every 10s.

## 7. Frontend details
- **Routing:** `/login?next=…` → `/` (create a party with a video picker, start and end times, and allowList chips; then copy the link) → `/w/:code`.
- **PartyPage renders by status:**
  - Error (404, 403, 410) → ErrorScreen.
  - SCHEDULED → Lobby.
  - IN_PROGRESS → HostPlayer or ViewerPlayer.
  - HOST_DISCONNECTED → paused player with a countdown overlay.
  - ENDED → end screen.
  - Host on a second device → "You're hosting on another device".
- **HostPlayer:** custom controls. VOD: play/pause/seek. LIVE: play/pause and a LIVE badge. It sends heartbeats carrying `stateVersion`.
- **ViewerPlayer:** `controls=false`, with keyboard and clicks on the video blocked. Viewers get only volume and fullscreen. A "Tap to join" button satisfies the browser's autoplay rule.
- **Sync (`src/sync`, unit-tested):**
  - The server clock offset comes from ping round-trips.
  - `expected = timeElapsed + (PLAYING ? now+offset−stateUpdatedAt : 0)`. For LIVE, expected = live edge.
  - Drift under 0.3s: ignore. Drift of 0.3–2s: set `playbackRate` to 0.95 or 1.05. Drift over 2s: hard seek.
- **Reconnect:** auto-reconnect, then re-join and re-apply the snapshot.
- **Choosing a pod:** the frontend connects to `VITE_WS_URL`. A query param `?pod=8083` overrides it, so the multi-pod demo can put the host and a viewer on different pods.

## 8. Edge cases (each one is a test or a demo step)
1. Opening a link while not logged in → login → back to the party.
2. Phone not on the allowList → 403 screen, and the WebSocket SUBSCRIBE is refused.
3. Unknown link → 404. Ended party → 410.
4. Joining before Start → lobby with a countdown.
5. Late join to VOD → correct position, whether the video is playing or paused.
6. Late join to LIVE → live edge.
7. Non-host sends a crafted control frame → rejected.
8. Host disconnects → viewers pause and see a countdown. Host returns in time → restored. Grace expires → ENDED everywhere.
9. Host refreshes the page → same-device takeover, and the party doesn't end.
10. Host opens the party on a second device → rejected.
11. Non-host on two devices → both in sync, counted once, chat on both.
12. `scheduled_end_time` passes, VOD finishes, or the party is never started → ENDED.
13. Invalid create input → 400 with field errors.
14. **Host on pod A and viewer on pod B** → play, pause, seek and chat all propagate.
15. Stale heartbeat after a PAUSE → dropped (version check).
16. Kafka down → same-pod sync and late join still work, and other pods catch up afterwards.
17. Chat XSS is escaped by React. Long or spammy messages → rejected or rate-limited.
18. SEEK on LIVE → no seek UI, and the server rejects it.

## 9. Build order
1. **Persist the docs.** Write `docs/PLAN.md` (this plan) and a skeleton `README.md`.
2. **Scaffold.** Parent pom, 3 modules, docker-compose, mvnw (generated with the `maven` Docker image), scripts.
3. **watchparty-service.** Migrations, entities, auth, device, create/link/metrics REST, AccessService, lifecycle and their tests.
4. **Kafka.** Streaming Platform catalog + heartbeat producer, then the watchparty producer and the persist, broadcast and chat consumers.
5. **WebSocket layer.** Interceptor, join/control/chat/reaction, presence table, host single-device rule, grace timer and scheduler.
6. **Gateway routes.**
7. **Frontend.**
8. **Tests and README.** Write the tests, then finish the README: setup, demo script and review guide.

## 10. README contents (local setup)
- **Prerequisites:** Java 21, Node 20+, Docker.
- **Start the infra:** `docker compose up -d` (Postgres 5432, Kafka 9092, kafka-ui 8090).
- **Start the backend:** `./scripts/start-all.sh` runs gateway 8080, streaming 8082, watchparty pod A 8081 and pod B 8083 (`SERVER_PORT`/`POD_ID` env), plus the frontend at 5173. Manual `./mvnw -pl … spring-boot:run` commands are listed too.
- **Seed users and demo:** use 3 browser profiles or incognito windows (Alice, Bob, Carol). The demo walks through edge cases 1–18, including the two-pod demo.
- **Config knobs:** grace period, heartbeat interval, drift thresholds.
- **Troubleshooting:** ports in use, Kafka not ready, autoplay blocked.
- **Review guide:** a file-to-HLD map, a list of every ★ change with the reasoning, and "where to look" pointers per requirement.

## 11. Verification
- **`./mvnw test`:**
  - Unit tests: PlaybackService position math, AccessService, status transitions, the stale-heartbeat version check.
  - **Testcontainers** (Postgres + Kafka): link resolution 200/403/404/410; a heartbeat updates `time_elapsed`; a stale heartbeat is dropped.
  - **Two Spring contexts on different ports sharing one Kafka:** a STOMP client on pod B receives a PAUSE sent by the host on pod A.
  - Other WebSocket checks: a non-host control is rejected, a non-invited SUBSCRIBE is denied, a second host device is rejected, and host disconnect → HOST_AWAY → ENDED (short grace period in tests).
- **`cd frontend && npm test`:** Vitest for the sync/drift functions and the clock offset.
- **`cd e2e && npx playwright test`:** Alice, Bob and Carol in separate contexts, with Bob on pod B. Covered: create → share → Bob joins → host play/seek reflects on Bob within 1s → Carol sees 403 → late join position → host closes the tab → countdown → ended.
- **Manual:** follow the README demo script, and watch the `elapsed_timestamp` events in kafka-ui.

---

## Appendix: changes made during implementation

Everything above was built as planned. These are the differences and additions:

- **Sample videos.** The Google sample-video bucket now answers 403, so the catalog uses Blender films from
  Wikimedia Commons as VP9 WebM. WebM also plays in open-source Chromium builds, unlike H.264 MP4. The
  "VOD finished" demo uses a 10-second clip.
- **Postgres port.** Postgres is exposed on host port **5433**, because 5432 was already taken locally.
- **Host-disconnect safety net** (`LifecycleScheduler.detectMissingHosts`). If a pod shuts down cleanly, the
  3-second host-disconnect debounce timer dies with it. The scheduler now also treats an in-progress party
  whose host session has no live presence row on two consecutive ticks as "host away". An integration test
  covers this.
- **Demo mode on the login page.** Login and device id can be kept per tab (`sessionStorage`), so one browser
  window can act as several users or devices.
- **Testcontainers on Docker 29.**
  - Testcontainers is 1.21.4, the first version that supports Docker 29's minimum API version.
  - Kafka runs as a plain container with a fixed host port. Testcontainers' own `KafkaContainer` advertises
    `0.0.0.0` on this Docker Desktop version, which Kafka refuses.
- **Clean builds.** `start-all.sh` always builds with `clean`. iCloud-synced folders leave `X 2.class` copies
  in `target/`, which break the Spring Boot repackage step.
- **Kafka down: measured behaviour.** Same-pod viewers receive control events after about 5 seconds: the
  producer's delivery timeout, followed by the local fallback. Late joiners are unaffected, because the state
  is read from the DB.
