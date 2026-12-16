import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Api } from '../api/http';
import type { PartyConnection } from '../api/realtime';
import { HEARTBEAT_MS } from '../config';
import type { ClockSync } from '../sync/clock';
import type { PartyState } from '../sync/partyState';
import { formatTime } from '../sync/playback';
import { PlayerFrame } from './PlayerFrame';
import { usePlayerSync } from './usePlayerSync';
import { useVideoTime } from './useVideoTime';
import { VolumeControl } from './VolumeControl';

/**
 * The host's player: play/pause for everything, seek for VOD only, end party.
 * Also sends heartbeats (position + state version) to Streaming Platform -> Kafka elapsed_timestamp.
 */
export function HostPlayer({ state, conn, clock, overlay }: {
  state: PartyState;
  conn: PartyConnection;
  clock: ClockSync;
  overlay?: ReactNode;
}) {
  const video = useRef<HTMLVideoElement>(null);
  const container = useRef<HTMLDivElement>(null);
  const { autoplayBlocked, resume, debug } = usePlayerSync(video, state, clock, 'host');
  const currentMs = useVideoTime(video);
  const [scrubMs, setScrubMs] = useState<number | null>(null);
  const scrubTimer = useRef<number>();
  const live = state.video.type === 'LIVE';
  const durationMs = state.video.durationSec * 1000;
  const playing = state.playbackState === 'PLAYING';

  const stateRef = useRef(state);
  stateRef.current = state;
  useEffect(() => {
    const id = window.setInterval(() => {
      const s = stateRef.current;
      const v = video.current;
      if (s.status !== 'IN_PROGRESS' || !v) return;
      Api.heartbeat({
        watchPartyId: s.watchPartyId,
        positionMs: Math.round(v.currentTime * 1000),
        playbackState: s.playbackState,
        stateVersion: s.stateVersion,
      }).catch(() => { /* next heartbeat will try again */ });
    }, HEARTBEAT_MS);
    return () => window.clearInterval(id);
  }, []);

  const position = () => (video.current?.currentTime ?? 0) * 1000;
  const togglePlay = () => conn.control(playing ? 'PAUSE' : 'PLAY', position());

  // Seek is committed 250ms after the user stops dragging.
  const onScrub = (ms: number) => {
    setScrubMs(ms);
    window.clearTimeout(scrubTimer.current);
    scrubTimer.current = window.setTimeout(() => {
      conn.control('SEEK', ms);
      window.setTimeout(() => setScrubMs(null), 500);
    }, 250);
  };

  const end = () => {
    if (window.confirm('End the watch party for everyone?')) conn.control('END', position());
  };

  const controls = (
    <div className="controls" data-testid="host-controls">
      <button className="primary" onClick={togglePlay} disabled={state.status !== 'IN_PROGRESS'}
              data-testid="play-pause">
        {playing ? '❚❚ Pause' : '▶ Play'}
      </button>
      {live ? (
        <span className="muted">Live stream: seeking is disabled</span>
      ) : (
        <>
          <input className="seek" type="range" min={0} max={durationMs} step={1000} aria-label="Seek"
                 data-testid="seek" value={scrubMs ?? currentMs}
                 disabled={state.status !== 'IN_PROGRESS'}
                 onChange={(e) => onScrub(Number(e.target.value))} />
          <span className="time">{formatTime(scrubMs ?? currentMs)} / {formatTime(durationMs)}</span>
        </>
      )}
      <VolumeControl video={video} container={container} />
      <button className="danger" onClick={end}>End party</button>
    </div>
  );

  return (
    <PlayerFrame ref={video} containerRef={container} state={state} overlay={overlay}
                 autoplayBlocked={autoplayBlocked} onResume={resume} controls={controls} debug={debug} />
  );
}
