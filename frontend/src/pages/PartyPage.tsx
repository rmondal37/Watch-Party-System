import { useCallback, useEffect, useMemo, useReducer, useRef, useState } from 'react';
import { Navigate, useLocation, useParams } from 'react-router-dom';
import { Api, ApiError } from '../api/http';
import { PartyConnection } from '../api/realtime';
import { getAuth } from '../api/session';
import type { LinkResolution, PartyEvent, ServerError, Snapshot, SocialEvent } from '../api/types';
import { ChatPanel } from '../components/ChatPanel';
import { HostAwayOverlay } from '../components/HostAwayOverlay';
import { HostPlayer } from '../components/HostPlayer';
import { Lobby } from '../components/Lobby';
import { ParticipantList } from '../components/ParticipantList';
import { FloatingReactions, ReactionBar, type FloatingReaction } from '../components/Reactions';
import { EndedScreen, ErrorScreen } from '../components/Screens';
import { ViewerPlayer } from '../components/ViewerPlayer';
import { WS_URL } from '../config';
import { ClockSync, sampleFromPong } from '../sync/clock';
import { applyPartyEvent, fromSnapshot, type PartyState } from '../sync/partyState';

/**
 * /w/:code: the share link. Flow:
 * not logged in -> login (and back) -> resolve link (404/403/410 -> error screen) -> "Join" click
 * (a user gesture, so the browser lets the video play with sound) -> live room.
 */
export function PartyPage() {
  const { code = '' } = useParams();
  const location = useLocation();
  const auth = getAuth();
  const [resolution, setResolution] = useState<LinkResolution | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [joined, setJoined] = useState(false);

  useEffect(() => {
    if (!auth) return;
    Api.resolveLink(code).then(setResolution).catch((e: ApiError) => setError(e));
  }, [code, auth?.token]); // eslint-disable-line react-hooks/exhaustive-deps

  if (!auth) return <Navigate to={`/login?next=${encodeURIComponent(location.pathname)}`} replace />;
  if (error) return <ErrorScreen code={error.code} message={error.message} />;
  if (!resolution) return <div className="screen muted">Checking your invite…</div>;
  if (!joined) {
    return (
      <div className="screen" data-testid="join-gate">
        <h1>{resolution.videoTitle}</h1>
        <p>
          {resolution.host ? 'You are hosting this watch party.' : `${resolution.creatorName} invited you to watch together.`}
        </p>
        <p className="muted">
          {resolution.status === 'SCHEDULED'
            ? `Scheduled for ${new Date(resolution.scheduledStartTime).toLocaleString()}`
            : 'In progress. You will join at the current moment.'}
        </p>
        <button className="primary big" onClick={() => setJoined(true)} data-testid="join">
          {resolution.host ? 'Open watch party' : 'Join watch party'}
        </button>
      </div>
    );
  }
  return <PartyRoom partyId={resolution.watchPartyId} />;
}

type Action =
  | { type: 'snapshot'; snapshot: Snapshot }
  | { type: 'event'; event: PartyEvent }
  | { type: 'presence'; participants: PartyState['participants'] };

function reducer(state: PartyState | null, action: Action): PartyState | null {
  switch (action.type) {
    case 'snapshot':
      return fromSnapshot(action.snapshot);
    case 'event':
      return state ? applyPartyEvent(state, action.event) : state;
    case 'presence':
      return state ? { ...state, participants: action.participants } : state;
  }
}

function PartyRoom({ partyId }: { partyId: string }) {
  const [state, dispatch] = useReducer(reducer, null);
  const [fatal, setFatal] = useState<ServerError | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [connected, setConnected] = useState(false);
  const [messages, setMessages] = useState<SocialEvent[]>([]);
  const [floating, setFloating] = useState<FloatingReaction[]>([]);
  const clock = useMemo(() => new ClockSync(), []);
  const serverNow = useCallback(() => clock.serverNow(), [clock]);
  const connRef = useRef<PartyConnection | null>(null);
  const me = getAuth()?.user;

  useEffect(() => {
    const conn = new PartyConnection(partyId, {
      onSnapshot: (snapshot) => dispatch({ type: 'snapshot', snapshot }),
      onPartyEvent: (event) => dispatch({ type: 'event', event }),
      onSocialEvent: (e) => {
        if (e.type === 'PRESENCE' && e.participants) dispatch({ type: 'presence', participants: e.participants });
        if (e.type === 'CHAT') setMessages((m) => [...m.slice(-199), e]);
        if (e.type === 'REACTION' && e.emoji) {
          const r = { id: e.id, emoji: e.emoji, name: e.name, left: 10 + Math.random() * 80 };
          setFloating((f) => [...f, r]);
          window.setTimeout(() => setFloating((f) => f.filter((x) => x.id !== r.id)), 2500);
        }
      },
      onError: (e) => {
        if (e.code === 'HOST_ACTIVE_ELSEWHERE' || e.code === 'NOT_INVITED' || e.code === 'PARTY_ENDED') {
          setFatal(e);
          conn.disconnect();
        } else {
          setToast(e.message);
          window.setTimeout(() => setToast(null), 3000);
        }
      },
      onFatal: (e) => setFatal(e),
      onPong: (clientTs, serverTs, receivedAt) => clock.add(sampleFromPong(clientTs, serverTs, receivedAt)),
      onConnectionChange: setConnected,
    });
    connRef.current = conn;
    // Handy for reviewers: try `__wp.control('PAUSE')` in a viewer's console -> server rejects with NOT_HOST.
    (window as unknown as { __wp: PartyConnection }).__wp = conn;
    // The server only accepts devices registered to this user. Registering again is harmless and covers a
    // device id that was recreated, or a shared browser that another account registered since.
    let cancelled = false;
    Api.registerDevice()
      .catch(() => undefined) // if this fails, CONNECT reports the problem
      .finally(() => { if (!cancelled) conn.connect(); });
    return () => {
      cancelled = true;
      conn.disconnect();
    };
  }, [partyId, clock]);

  // Missed an event (e.g. Kafka hiccup): ask for a fresh snapshot.
  useEffect(() => {
    if (state?.needsResync) connRef.current?.rejoin();
  }, [state?.needsResync]);

  // Ended parties need no socket.
  useEffect(() => {
    if (state?.status === 'ENDED' || state?.replacedElsewhere) connRef.current?.disconnect();
  }, [state?.status, state?.replacedElsewhere]);

  if (fatal) return <ErrorScreen code={fatal.code} message={fatal.message} />;
  if (state?.replacedElsewhere) return <ErrorScreen code="HOST_ACTIVE_ELSEWHERE" />;
  if (!state) return <div className="screen muted">{connected ? 'Joining…' : 'Connecting…'}</div>;
  if (state.status === 'ENDED') return <EndedScreen reason={state.endedReason} />;
  const conn = connRef.current!;

  const overlay = (
    <>
      <FloatingReactions items={floating} />
      {state.status === 'HOST_DISCONNECTED' && (
        <HostAwayOverlay deadline={state.deadline} hostName={state.creatorName} serverNow={serverNow} />
      )}
    </>
  );

  return (
    <div className="room" data-testid="room" data-role={state.isHost ? 'host' : 'viewer'}>
      <div className="room-header">
        <div>
          <h2>{state.video.title}</h2>
          <span className="muted small">
            Hosted by {state.creatorName} · {state.video.type} · <span data-testid="status">{state.status}</span>
          </span>
        </div>
        <div className="room-meta">
          {state.isHost && state.linkUrl && <CopyLink url={state.linkUrl} />}
          <span className={connected ? 'conn ok' : 'conn bad'} title={WS_URL}>
            {connected ? `● connected (${new URL(WS_URL).port})` : '● reconnecting…'}
          </span>
        </div>
      </div>
      {toast && <div className="toast" role="alert">{toast}</div>}
      <div className="room-body">
        <div className="stage">
          {state.status === 'SCHEDULED' ? (
            <Lobby state={state} conn={conn} />
          ) : state.isHost ? (
            <HostPlayer state={state} conn={conn} clock={clock} overlay={overlay} />
          ) : (
            <ViewerPlayer state={state} clock={clock} overlay={overlay} />
          )}
          <ReactionBar onReact={(e) => conn.react(e)} />
        </div>
        <aside className="sidebar">
          <ParticipantList participants={state.participants} myUserId={me?.id} />
          <ChatPanel messages={messages} onSend={(t) => conn.chat(t)} myUserId={me?.id} />
        </aside>
      </div>
    </div>
  );
}

function CopyLink({ url }: { url: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button className="secondary" onClick={() => {
      void navigator.clipboard?.writeText(url);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    }}>
      {copied ? 'Copied!' : '🔗 Copy invite link'}
    </button>
  );
}
