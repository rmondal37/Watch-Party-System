import { forwardRef, type ReactNode } from 'react';
import { DEBUG } from '../config';
import type { PartyState } from '../sync/partyState';
import { formatTime } from '../sync/playback';
import type { SyncDebug } from './usePlayerSync';

interface Props {
  state: PartyState;
  containerRef: React.RefObject<HTMLDivElement>;
  overlay?: ReactNode;
  autoplayBlocked: boolean;
  onResume(): void;
  controls: ReactNode;
  debug: SyncDebug;
}

/** Video + overlays shared by HostPlayer and ViewerPlayer. The video never shows native controls. */
export const PlayerFrame = forwardRef<HTMLVideoElement, Props>(function PlayerFrame(
  { state, containerRef, overlay, autoplayBlocked, onResume, controls, debug },
  ref,
) {
  const live = state.video.type === 'LIVE';
  return (
    <div className="player" ref={containerRef} data-testid="player" data-status={state.status}
         data-playback={state.playbackState} data-version={state.stateVersion}>
      <div className="video-wrap">
        <video
          ref={ref}
          src={state.video.url}
          playsInline
          preload="auto"
          loop={live}
          tabIndex={-1}
          onContextMenu={(e) => e.preventDefault()}
        />
        {live && <span className="badge live-badge">● LIVE</span>}
        {autoplayBlocked && state.status === 'IN_PROGRESS' && (
          <button className="overlay-button" onClick={onResume}>▶ Click to start playback</button>
        )}
        {overlay}
      </div>
      {controls}
      {DEBUG && (
        <div className="debug" data-testid="sync-debug">
          v{state.stateVersion} · {state.status}/{state.playbackState} · expected {formatTime(debug.expectedMs)} (
          {Math.round(debug.expectedMs)}ms) · actual {Math.round(debug.actualMs)}ms · drift {Math.round(debug.driftMs)}ms ·
          action {debug.action} · clock offset {Math.round(debug.offsetMs)}ms
        </div>
      )}
    </div>
  );
});
