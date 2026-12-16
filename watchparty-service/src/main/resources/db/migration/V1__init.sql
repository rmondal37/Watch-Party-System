-- Entities from the HLD: User, Device, WatchParty (+ allowList), Link.
-- Columns marked (*) are additions to the HLD; see README "Design changes".

create table users (
    id           uuid primary key,
    phone_number varchar(15)  not null unique,
    name         varchar(100) not null,
    image_url    varchar(500),
    created_at   timestamptz  not null default now()
);

create table devices (
    device_id    varchar(64) primary key,
    user_id      uuid        not null references users (id),
    last_seen_at timestamptz not null default now()
);

create table watch_parties (
    id                     uuid primary key,
    creator_id             uuid        not null references users (id),
    video_id               varchar(64) not null,
    time_elapsed_ms        bigint      not null default 0,
    scheduled_start_time   timestamptz not null,
    scheduled_end_time     timestamptz not null,
    playback_state         varchar(16) not null,          -- (*) PLAYING | PAUSED
    state_updated_at       timestamptz not null,          -- (*) when time_elapsed_ms was true
    status                 varchar(24) not null,          -- (*) SCHEDULED | IN_PROGRESS | HOST_DISCONNECTED | ENDED
    host_disconnected_at   timestamptz,                   -- (*) start of the host grace period
    active_host_device_id  varchar(64),                   -- (*) host is limited to one device
    active_host_session_id varchar(64),                   -- (*) the host's current WebSocket session
    ended_reason           varchar(32),                   -- (*)
    version                bigint      not null default 0, -- (*) bumped on every playback/lifecycle change
    created_at             timestamptz not null default now()
);

create index idx_watch_parties_creator on watch_parties (creator_id);
create index idx_watch_parties_status on watch_parties (status);

create table watch_party_allow_list (
    watch_party_id uuid        not null references watch_parties (id) on delete cascade,
    phone_number   varchar(15) not null,
    primary key (watch_party_id, phone_number)
);

create index idx_allow_list_phone on watch_party_allow_list (phone_number);

create table links (
    id             uuid primary key,
    url            varchar(16) not null unique, -- short code; share URL is <frontend>/w/<url>
    watch_party_id uuid        not null references watch_parties (id) on delete cascade
);

-- (*) Who is connected right now, on which pod. Shared by all pods instead of in-memory state.
create table party_presence (
    session_id     varchar(64) primary key,
    pod_id         varchar(64) not null,
    watch_party_id uuid        not null references watch_parties (id) on delete cascade,
    user_id        uuid        not null references users (id),
    device_id      varchar(64) not null,
    is_host        boolean     not null,
    connected_at   timestamptz not null,
    last_seen      timestamptz not null
);

create index idx_presence_party on party_presence (watch_party_id);
create index idx_presence_pod on party_presence (pod_id);
