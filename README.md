# Watch Party System

Synchronized watch parties: a host creates a party for an existing platform video, invites people by phone
number, shares a link, and everyone watches in sync under the host's control, with chat and emoji reactions.
VOD and (simulated) live content, late joiners, multiple devices per user and host disconnects are handled.

- **Backend:** Java 21, Spring Boot 3.4, three services (API Gateway, WatchParty Service, Streaming Platform),
  Postgres, Kafka.
- **Frontend:** React + TypeScript (Vite), STOMP over WebSocket.
- **The plan this was built from:** [docs/PLAN.md](docs/PLAN.md). It includes the status lifecycle and the
  multi-pod reasoning.

---

## 1. Run it locally

**Prerequisites:** Java 21, Node 20+, Docker Desktop (running), internet access (the sample videos stream from
Wikimedia Commons).

```bash
./scripts/start-all.sh
```

This one script:
1. starts Postgres, Kafka and Kafka UI in Docker and waits until they are healthy;
2. builds the backend with the Maven wrapper (the first run downloads dependencies, which takes a few minutes);
3. starts every service and waits for it to be healthy.

| What | Where |
|---|---|
| App (WebSocket to **pod A**) | http://localhost:5173 |
| App (WebSocket to **pod B**) | http://localhost:5173/?pod=8083 (remembered by that tab) |
| API Gateway (REST) | http://localhost:8080 |
| WatchParty Service pod A / pod B | :8081 / :8083 |
| Streaming Platform | :8082 |
| Kafka UI (watch `elapsed_timestamp`) | http://localhost:8090 |
| Postgres | localhost:**5433** (db, user and password are all `watchparty`) |

Stop the services with:

```bash
./scripts/stop-all.sh
```

To also stop the Docker containers, add `--infra`:

```bash
./scripts/stop-all.sh --infra
```

Logs are written to `logs/<service>.log`.

**Options** (environment variables for `start-all.sh`):
- `HOST_GRACE=60s`: how long viewers wait for a disconnected host.
- `SKIP_BUILD=1`: skip the Maven build.
- `SINGLE_POD=1`: start only pod A.

To run a service by hand instead:

```bash
./mvnw -q clean -DskipTests install
java -jar streaming-platform/target/streaming-platform-1.0.0-SNAPSHOT.jar
SERVER_PORT=8081 POD_ID=pod-a java -jar watchparty-service/target/watchparty-service-1.0.0-SNAPSHOT.jar
SERVER_PORT=8083 POD_ID=pod-b java -jar watchparty-service/target/watchparty-service-1.0.0-SNAPSHOT.jar
java -jar api-gateway/target/api-gateway-1.0.0-SNAPSHOT.jar
cd frontend && npm install && npm run dev
```

### Users and devices for the demo

Login is a **mock phone login** with no OTP. Three users are seeded, with one-click buttons on the login page:

| User | Phone | Role in the demo |
|---|---|---|
| Alice | 9000000001 | host |
| Bob | 9000000002 | invited |
| Carol | 9000000003 | **not** invited |

Any other number also works; it is created on first login, with a name.

A **device** is one browser profile, because the device id lives in `localStorage`. To have several users or
devices in one browser window, tick **"Demo mode: this tab is a separate device"** on the login page. That tab
then keeps its login and device id in `sessionStorage`. Separate browser profiles or browsers work too.

Add `?debug=1` to a party URL to show the sync internals under the player: state version, expected vs actual
position, drift, the correction applied and the clock offset.

---

## 2. How it maps to the HLD

| HLD | Code |
|---|---|
| **Client** | [frontend/](frontend/src): React SPA |
| **API Gateway** | [api-gateway/](api-gateway/src/main/resources/application.yml): Spring Cloud Gateway. Routes REST to the services and load-balances WatchParty Service pods (health-checked), plus CORS |
| **WatchParty Service** | [watchparty-service/](watchparty-service/src/main/java/com/watchparty/service): parties, links, access, WebSocket, Kafka consumers. Runs as **2 pods** |
| **WatchParty Streaming Platform** | [streaming-platform/](streaming-platform/src/main/java/com/watchparty/streaming): video catalog ([VideoCatalog](streaming-platform/src/main/java/com/watchparty/streaming/VideoCatalog.java)), host heartbeats → Kafka ([HeartbeatController](streaming-platform/src/main/java/com/watchparty/streaming/HeartbeatController.java)) |
| **Kafka `elapsed_timestamp`** | [Topics](watchparty-common/src/main/java/com/watchparty/common/Topics.java), event [PartyEvent](watchparty-common/src/main/java/com/watchparty/common/PartyEvent.java), consumers [PersistConsumer](watchparty-service/src/main/java/com/watchparty/service/kafka/PersistConsumer.java) and [BroadcastConsumer](watchparty-service/src/main/java/com/watchparty/service/kafka/BroadcastConsumer.java) |
| **User → WatchParty Service** arrow | STOMP WebSocket `ws://<pod>/ws`: [WebSocketConfig](watchparty-service/src/main/java/com/watchparty/service/realtime/WebSocketConfig.java), [PartyMessageController](watchparty-service/src/main/java/com/watchparty/service/realtime/PartyMessageController.java) |
| Entity **User** {userId, phoneNumber, name, image} | [User.java](watchparty-service/src/main/java/com/watchparty/service/domain/User.java) |
| Entity **Device** {deviceId, userId} | [Device.java](watchparty-service/src/main/java/com/watchparty/service/domain/Device.java), `POST /api/devices` |
| Entity **WatchParty** {id, allowList, creator_id, video_id, time_elapsed, scheduled_start/end_time} | [WatchParty.java](watchparty-service/src/main/java/com/watchparty/service/domain/WatchParty.java), table `watch_party_allow_list` |
| Entity **Link** {id, url, watchPartyId} | [Link.java](watchparty-service/src/main/java/com/watchparty/service/domain/Link.java). `url` holds the short code; the share URL is `http://localhost:5173/w/<url>` |
| Entity **Video(?)** | [Video.java](watchparty-common/src/main/java/com/watchparty/common/Video.java). Owned by Streaming Platform, looked up by `video_id` |
| `POST /watchParties -> url` | `POST /api/watchParties` → `{id, url}` |
| `GET /metrics/{watchPartyId} -> {count, []}` | `GET /api/metrics/{id}` → `{count, participants[]}`. A live-presence stub only, as agreed |
| `GET /{url}` | `GET /api/links/{url}` → 200, or 404 / 403 / 410. The SPA route `/w/{url}` calls it |

The schema is in [V1__init.sql](watchparty-service/src/main/resources/db/migration/V1__init.sql). Columns marked `(*)` are additions to the HLD.

**Extra REST endpoints the UI needs:**
- `POST /api/auth/login`
- `GET /api/auth/me`
- `GET /api/watchParties` (parties I host or am invited to)
- `GET /api/watchParties/{id}`
- `PUT /api/watchParties/{id}/allowList` (host adds or removes invitees later; there is no UI for it)
- `GET /api/stream/videos`

**WebSocket protocol:**
- Subscribe to `/topic/party.{id}` and to `/user/queue/{party,errors,pong}`.
- Send `/app/party.{id}.{join|control|chat|reaction|ping}`.
- `control` is `{action: START|PLAY|PAUSE|SEEK|END, positionMs}`.

---

## 3. Changes to the design, and why

| # | Change | Why |
|---|---|---|
| 1 | **WebSocket (STOMP), not WebRTC** | The video comes from the platform/CDN, so nothing peer-to-peer needs to flow; only small control, chat and reaction messages do. WebRTC would make the host upload video to everyone, or bypass the server, so the server couldn't enforce host-only control or the allowList. It would still need a signalling server plus STUN/TURN. WebRTC is only worth it later for face cams or voice chat. |
| 2 | WatchParty gets **`playback_state` + `state_updated_at`** | `time_elapsed` alone can't place a late joiner. While playing, the position is `time_elapsed + (now − state_updated_at)`. See [PlaybackMath](watchparty-service/src/main/java/com/watchparty/service/service/PlaybackMath.java) and [playback.ts](frontend/src/sync/playback.ts). |
| 3 | WatchParty gets **`status`** (+ `host_disconnected_at`, `ended_reason`, `version`) | Needed for the lobby, the host-disconnect timer, auto-end and refusing ended links. See §4. |
| 4 | **Both heartbeats and play/pause/seek go through Kafka `elapsed_timestamp`** | With several pods, the host's socket and the viewers' sockets sit on different pods. Each pod consumes every event in its own consumer group and forwards it to its own sockets. Play/pause is written to the DB *before* publishing, so late joiners on any pod read the right state. |
| 5 | **`version` on every state change**; heartbeats carry the version the host saw | A heartbeat sent before a PAUSE but delivered after it would otherwise restart playback in the DB. Stale heartbeats are dropped in one conditional UPDATE ([WatchPartyRepository.applyHeartbeat](watchparty-service/src/main/java/com/watchparty/service/repo/WatchPartyRepository.java)). Browsers ignore older events in the same way ([partyState.ts](frontend/src/sync/partyState.ts)). |
| 6 | **`creator_id` from the auth token**, not the request body | Nobody can create a party as someone else. |
| 7 | **Server-side authorisation** in addition to the separate host/viewer UIs | Covers the allowList on SUBSCRIBE ([StompAuthInterceptor](watchparty-service/src/main/java/com/watchparty/service/realtime/StompAuthInterceptor.java)), host-only control, no SEEK on LIVE, and only the active host session may control. A viewer forging a frame gets `NOT_HOST`. |
| 8 | **Presence in a `party_presence` table**, not in pod memory | Shared by all pods, without adding Redis. Each pod refreshes `last_seen` for its sockets, so a crashed pod's sessions go stale and are cleaned up. |
| 9 | **Host limited to one device** (`active_host_device_id`) | Your rule. A second device gets `HOST_ACTIVE_ELSEWHERE`. The *same* device reconnecting (refresh, new tab, network blip) takes over, so a refresh never locks the host out. |
| 10 | **Chat and reactions on a separate `party_chat` topic** with 1-minute retention | Ephemeral: never written to the DB, but they still need to reach users on other pods. |
| 11 | **Streaming Platform owns the catalog**; WatchParty Service validates `video_id` against it | Matches "video_id is an existing platform video". |

### Alternative considered: party affinity (all members on one pod)

Chat and reactions travel through Kafka (`party_chat`) only because members of one party can be connected to
different pods. Another option is to route every connection of a party to a single **owner pod**. That pod
could then fan out chat, reactions and presence in memory, with no Kafka.

**How it would work:**
1. Choose an owner pod per party. Either hash the party id onto the healthy pods, or keep a lease in the DB
   (`owner_pod`, `owner_lease_until`), claimed on the first join and renewed by the owner.
2. Send clients to that pod. `GET /api/links/{url}` returns the owner's WebSocket URL, or the gateway routes
   `/ws?party=<id>` by party id.
3. The owner pod delivers chat, reactions, presence and play/pause to its local sockets directly.

| | Current: shared bus (Kafka `party_chat`) | Party affinity |
|---|---|---|
| Chat / reaction path | pod → Kafka → every pod → sockets | pod → sockets (in memory) |
| Ephemerality | Never in the DB; sits in Kafka for up to 60s | Never stored anywhere |
| Presence | `party_presence` table shared by all pods | Memory of the owner pod |
| Pod crash | Only members on that pod reconnect | **Whole party** drops; another pod must take over the lease and everyone reconnects |
| Scaling pods up or down | Nothing to move | Parties must be reassigned and their connections moved |
| Load balance | Even: any connection on any pod | Uneven: one party is capped by one pod's capacity |
| Routing | Plain WebSocket to any pod (HLD's direct User → WatchParty Service arrow) | Needs party-aware routing (link lookup or gateway) |

**Unchanged in either design:**
- Heartbeats enter through the Streaming Platform, a separate service, so Kafka `elapsed_timestamp` is still
  needed to reach the WatchParty Service and to write `time_elapsed` through `wp-persist`.
- The DB remains the record of party state, for late joiners and for crash recovery.

**Decision:** keep the shared bus for this submission.
- It follows the HLD's routing.
- A pod failure disrupts fewer people.
- The two-pod integration tests cover it.

Party affinity is a reasonable next step when party sizes are bounded (the allowList is capped at 50). It
would remove the `party_chat` topic and the presence table. If the goal is only to keep chat off Kafka,
swapping `party_chat` for **Redis Pub/Sub** also works: delivery is fire-and-forget, nothing touches disk, and
routing stays the same. The cost is one more piece of infrastructure.

---

## 4. Party status lifecycle

```
             host START                 host's socket drops (+3s debounce)
SCHEDULED ─────────────► IN_PROGRESS ─────────────────────► HOST_DISCONNECTED
    │                        ▲   │                               │      │
    │                        │   └──── host reconnects ◄─────────┘      │
    │                        │         (back to IN_PROGRESS, PAUSED)    │
    │ end time passed        │ host END / end time / VOD finished       │ grace (60s) expired /
    ▼                        ▼                                          ▼ end time passed
  ENDED ◄───────────────────────────────────────────────────────────────┘
```

`status` is the party's lifecycle. `playback_state` (PLAYING/PAUSED) is the video's state *inside* `IN_PROGRESS`.

All transitions live in [PartyStateService](watchparty-service/src/main/java/com/watchparty/service/service/PartyStateService.java). Each one:
1. locks the row (`SELECT … FOR UPDATE`);
2. re-checks its condition, so concurrent pods can't apply it twice;
3. bumps `version`;
4. publishes after commit.

Time-based transitions run in [LifecycleScheduler](watchparty-service/src/main/java/com/watchparty/service/service/LifecycleScheduler.java) on every pod.

---

## 5. Demo script (all the edge cases)

Run `./scripts/start-all.sh`. Then open three tabs, ticking **Demo mode** at login in each:

| Tab | User | URL |
|---|---|---|
| A | Alice | http://localhost:5173/login |
| B | Bob | http://localhost:5173/login?pod=8083&debug=1 (pod B) |
| C | Carol | http://localhost:5173/login |

| # | Edge case | Steps | Expected |
|---|---|---|---|
| 1 | Link opened while logged out | Open a party link in a fresh tab | Login page, then straight back to the party |
| 2 | Not on the allowList | Carol opens the link | "You're not invited…" (REST 403). The WebSocket SUBSCRIBE is refused as well |
| 3 | Unknown or ended link | Open `/w/nope`; open the link of an ended party | "Link not found" (404) / "has ended" (410) |
| 4 | Join before start | Alice creates a party inviting `9000000002` and opens it; Bob joins | Lobby with countdown and participants. Only Alice has **Start** |
| 5 | Late join (VOD) | Alice starts; wait; Bob joins | Bob starts at the current position (debug line: drift ≈ 0) |
| 6 | Late join (LIVE) | Create a party with *Live Channel*, start, join late | Everyone at the live edge. No seek bar, even for the host |
| 7 | Non-host tries to control | In Bob's devtools: `__wp.control('PAUSE')` | Toast "Only the host can control playback"; nothing changes |
| 8 | Host disconnects / returns / times out | Alice navigates away; then comes back within 60s; or doesn't | Bob: paused + "Alice disconnected… ends in 0:5x". On return: overlay gone, still paused, Alice presses Play. On timeout: "The host didn't come back in time" |
| 9 | Host refreshes | Alice reloads the page while playing | Party continues; no "host away" (3s debounce) |
| 10 | Host on a second device | Log in as Alice in another Demo-mode tab and open the party | "You're hosting this watch party on another device" |
| 11 | Non-host on two devices | Bob also joins from another tab (e.g. pod A) | Both in sync; listed once as "2 devices"; chat on both |
| 12 | Auto end | Use the *10 second clip* video; or set an end time 2 minutes ahead | "The video finished" / "scheduled end time was reached" |
| 13 | Invalid create | Past start time, end before start, invitee `12` | Field errors |
| 14 | Host on pod A, viewer on pod B | Tabs A and B as above | Play, pause, seek, chat and reactions all propagate (via Kafka) |
| 15 | Stale heartbeat | Covered by an automated test (§6) | Ignored |
| 16 | Kafka down | `docker stop wp-kafka`, then pause/play | Same-pod viewers still follow, after ~5s (the producer's delivery timeout, then a local fallback). Late join is still correct (DB). After `docker start wp-kafka`, other pods catch up |
| 17 | Chat abuse | Send `<script>…`, 501 chars, or 6 messages in 5s | Rendered as text; length capped; "Slow down a little" |
| 18 | Seek on LIVE | Host has no seek bar; `__wp.control('SEEK', 1000)` as host | `SEEK_NOT_ALLOWED` |
| + | Pod crash | `./scripts/kill-pod.sh a` while Alice (pod A) hosts | Within ~30s Bob sees "host disconnected". Alice's tab reconnects when the pod is back |

While doing this, Kafka UI (http://localhost:8090 → Topics → `elapsed_timestamp` → Messages) shows heartbeats
every 3s and every PLAY/PAUSE/SEEK/HOST_AWAY/ENDED event, keyed by party id.

---

## 6. Tests: how this was verified

| Command | What it covers |
|---|---|
| `./mvnw test` | **30 backend tests.** [MultiPodIntegrationTest](watchparty-service/src/test/java/com/watchparty/service/it/MultiPodIntegrationTest.java) (17) starts **two real WatchParty pods** on one Postgres and one Kafka (Testcontainers; needs Docker) and drives them with STOMP clients. Plus unit tests for position math, phone normalisation, rate limiting, tokens and the heartbeat endpoint |
| `cd frontend && npm test` | 18 unit tests for the client sync logic: late-join position, live edge, drift correction, clock offset, event ordering and versioning |
| `cd e2e && npm install && npx playwright test` | 5 browser tests in real Chrome, with Alice, Bob (pod B) and Carol in separate contexts. Needs the stack running: `HOST_GRACE=10s ./scripts/start-all.sh` |

The two-pod integration test checks:
- 400 / 401 / 403 / 404 / 410;
- host on pod A → viewer on pod B for START, PAUSE, SEEK and chat;
- late-join position;
- viewer control rejected; uninvited SUBSCRIBE refused; SEEK on LIVE rejected;
- second host device rejected, same-device takeover;
- host disconnect → HOST_AWAY → ENDED; return within grace → HOST_BACK; a refresh doesn't trigger "host away";
- the scheduler safety net; VOD finished → ENDED;
- heartbeats update `time_elapsed`, and stale or foreign ones are ignored.

## 7. Review guide: suggested reading order

1. [docs/PLAN.md](docs/PLAN.md) §2–3: the state machine and the multi-pod argument.
2. [V1__init.sql](watchparty-service/src/main/resources/db/migration/V1__init.sql): HLD entities plus additions.
3. [PartyStateService](watchparty-service/src/main/java/com/watchparty/service/service/PartyStateService.java): every transition, host rules and heartbeats. This is the core (≈330 lines).
4. [EventPublisher](watchparty-service/src/main/java/com/watchparty/service/kafka/EventPublisher.java), [PersistConsumer](watchparty-service/src/main/java/com/watchparty/service/kafka/PersistConsumer.java) and [BroadcastConsumer](watchparty-service/src/main/java/com/watchparty/service/kafka/BroadcastConsumer.java): the Kafka flow.
5. [StompAuthInterceptor](watchparty-service/src/main/java/com/watchparty/service/realtime/StompAuthInterceptor.java), [AccessService](watchparty-service/src/main/java/com/watchparty/service/service/AccessService.java) and [WatchPartyService.resolveLink](watchparty-service/src/main/java/com/watchparty/service/service/WatchPartyService.java): access control.
6. [LifecycleScheduler](watchparty-service/src/main/java/com/watchparty/service/service/LifecycleScheduler.java) and [SessionEventsListener](watchparty-service/src/main/java/com/watchparty/service/realtime/SessionEventsListener.java): disconnects and timers.
7. Frontend:
   - pure, tested logic: [sync/](frontend/src/sync);
   - the player loop: [usePlayerSync.ts](frontend/src/components/usePlayerSync.ts);
   - the two separate player UIs: [HostPlayer.tsx](frontend/src/components/HostPlayer.tsx) and [ViewerPlayer.tsx](frontend/src/components/ViewerPlayer.tsx);
   - the room: [PartyPage.tsx](frontend/src/pages/PartyPage.tsx).
8. The tests listed in §6. Each name states the behaviour it proves.

**Things worth checking by hand:**
- Tamper with a frame from devtools (`__wp.control(...)`, `__wp.chat(...)`).
- Kill a pod with `scripts/kill-pod.sh`.
- Stop Kafka.
- Watch `?debug=1` while throttling the network in devtools.

## 8. Known limitations and assumptions

- **Login is mocked.** HMAC token, no OTP. Both services share `AUTH_SECRET`.
- **"Live" is simulated.** A looping VOD with a shared virtual start time (`liveStartedAt`, fixed at 2026-01-01). The live edge is `(now − liveStartedAt) mod duration`. Real live would use HLS/DASH live-edge APIs.
- **Videos are public Blender films on Wikimedia Commons** (VP9 WebM, plays in any Chromium or Firefox). The Google sample bucket used by many demos now returns 403. Without internet, put files in `frontend/public/videos/` and change URLs in [VideoCatalog](streaming-platform/src/main/java/com/watchparty/streaming/VideoCatalog.java).
- **Host UI is server-confirmed.** The host's own player reacts when its command comes back as an event (tens of ms locally), so the host sees exactly what viewers see.
- **Metrics are a stub** (current participants), as agreed.
- **Chat rate limits are per pod.** Presence would move to Redis at real scale; the table keeps the demo dependency-free.
- **Two infrastructure gotchas:**
  - Postgres is on host port **5433**, to avoid clashing with a local Postgres.
  - If the project folder is synced by iCloud (e.g. `~/Documents`), iCloud can copy build output as `Foo 2.class`. Always build with `clean` (the start script does).
