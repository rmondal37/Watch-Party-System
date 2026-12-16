import type { PartyConnection } from '../api/realtime';
import type { PartyState } from '../sync/partyState';
import { formatTime } from '../sync/playback';
import { useNow } from './useNow';

/** SCHEDULED: everyone waits here; only the host can start. */
export function Lobby({ state, conn }: { state: PartyState; conn: PartyConnection }) {
  const now = useNow(1000);
  const startsIn = new Date(state.scheduledStartTime).getTime() - now;
  return (
    <div className="lobby" data-testid="lobby">
      {state.video.thumbnailUrl ? (
        <img src={state.video.thumbnailUrl} alt="" />
      ) : (
        // First frame as a preview; muted and paused, it never plays.
        <video className="preview" src={`${state.video.url}#t=5`} preload="metadata" muted playsInline />
      )}
      <div className="lobby-body">
        <h2>{state.video.title}</h2>
        {startsIn > 0 ? (
          <p>Scheduled to start in <strong className="countdown-inline">{formatTime(startsIn)}</strong></p>
        ) : (
          <p>The scheduled start time has passed.</p>
        )}
        {state.isHost ? (
          <>
            <button className="primary big" onClick={() => conn.control('START')} data-testid="start">
              ▶ Start watch party now
            </button>
            <p className="muted">Everyone in the lobby starts watching together when you press Start.</p>
          </>
        ) : (
          <p className="muted">Waiting for {state.creatorName} to start the watch party…</p>
        )}
        <p className="muted small">Ends at {new Date(state.scheduledEndTime).toLocaleString()}</p>
      </div>
    </div>
  );
}
