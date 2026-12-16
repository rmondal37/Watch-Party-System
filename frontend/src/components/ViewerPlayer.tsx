import { useRef, type ReactNode } from 'react';
import type { ClockSync } from '../sync/clock';
import type { PartyState } from '../sync/partyState';
import { formatTime } from '../sync/playback';
import { PlayerFrame } from './PlayerFrame';
import { usePlayerSync } from './usePlayerSync';
import { useVideoTime } from './useVideoTime';
import { VolumeControl } from './VolumeControl';

/**
 * A non-host's player: no play/pause/seek at all (the server would reject them anyway).
 * Only volume and fullscreen. Playback follows the host through usePlayerSync.
 */
export function ViewerPlayer({ state, clock, overlay }: {
  state: PartyState;
  clock: ClockSync;
  overlay?: ReactNode;
}) {
  const video = useRef<HTMLVideoElement>(null);
  const container = useRef<HTMLDivElement>(null);
  const { autoplayBlocked, resume, debug } = usePlayerSync(video, state, clock, 'viewer');
  const currentMs = useVideoTime(video);
  const live = state.video.type === 'LIVE';

  const controls = (
    <div className="controls" data-testid="viewer-controls">
      <span className="muted">
        {state.playbackState === 'PLAYING' ? '▶' : '❚❚'} {state.creatorName} (host) controls playback
      </span>
      {!live && <span className="time">{formatTime(currentMs)} / {formatTime(state.video.durationSec * 1000)}</span>}
      <VolumeControl video={video} container={container} />
    </div>
  );

  return (
    <PlayerFrame ref={video} containerRef={container} state={state} overlay={overlay}
                 autoplayBlocked={autoplayBlocked} onResume={resume} controls={controls} debug={debug} />
  );
}
