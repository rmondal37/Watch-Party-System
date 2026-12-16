import { useEffect, useRef, useState, type RefObject } from 'react';
import type { ClockSync } from '../sync/clock';
import type { PartyState } from '../sync/partyState';
import { driftAction, expectedPositionMs, liveEdgeMs } from '../sync/playback';

export interface SyncDebug {
  expectedMs: number;
  actualMs: number;
  driftMs: number;
  action: string;
  offsetMs: number;
}

/**
 * Keeps a <video> element in line with the server's playback state, 4 times a second.
 *
 * - Viewers follow the server continuously (rate nudge for small drift, seek for large drift).
 * - The host's own player is the source of truth while playing a VOD, so it is only realigned when the
 *   state version changes (e.g. after a page refresh or when the host comes back).
 * - Live: everyone, host included, is pinned to the live edge while playing.
 *
 * The host UI is driven by the server-confirmed state too: pressing Pause sends a command, and the player
 * pauses when the PAUSE event comes back (~tens of ms locally), so the host sees what viewers see.
 */
export function usePlayerSync(
  video: RefObject<HTMLVideoElement>,
  state: PartyState,
  clock: ClockSync,
  mode: 'host' | 'viewer',
) {
  const [autoplayBlocked, setAutoplayBlocked] = useState(false);
  const [debug, setDebug] = useState<SyncDebug>({ expectedMs: 0, actualMs: 0, driftMs: 0, action: '-', offsetMs: 0 });
  const stateRef = useRef(state);
  stateRef.current = state;
  const lastVersion = useRef(-1);

  useEffect(() => {
    const tick = () => {
      const v = video.current;
      if (!v || v.readyState < 1) return; // metadata not loaded yet
      const s = stateRef.current;
      const live = s.video.type === 'LIVE';
      const durationMs = s.video.durationSec * 1000;
      const serverNow = clock.serverNow();
      const playing = s.status === 'IN_PROGRESS' && s.playbackState === 'PLAYING';
      const versionChanged = s.stateVersion !== lastVersion.current;
      lastVersion.current = s.stateVersion;

      let expected = live
        ? liveEdgeMs(s.video.liveStartedAt ?? 0, durationMs, serverNow)
        : Math.min(expectedPositionMs(s, serverNow), durationMs);
      if (live && Number.isFinite(v.duration) && v.duration > 0) {
        expected = Math.min(expected, v.duration * 1000 - 250);
      }
      const actual = v.currentTime * 1000;
      const follow = mode === 'viewer' || live;
      let action = 'none';

      if (playing) {
        // A finished VOD reports paused; play() would restart it from 0:00, and the host's heartbeats would
        // then drag the party back to the start so it never ends. Stay on the last frame: the host's next
        // heartbeat reports the full duration and the server ends the party (VIDEO_FINISHED).
        const finished = !live && v.ended;
        if (v.paused && !finished) {
          v.play().then(() => setAutoplayBlocked(false)).catch(() => setAutoplayBlocked(true));
        }
        if (follow || versionChanged) {
          const a = driftAction(actual, expected);
          if (a.kind === 'seek' || (versionChanged && Math.abs(expected - actual) > 1000)) {
            v.currentTime = expected / 1000;
            v.playbackRate = 1;
            action = 'seek';
          } else if (a.kind === 'rate' && follow) {
            v.playbackRate = a.rate;
            action = `rate ${a.rate}`;
          } else {
            v.playbackRate = 1;
          }
        }
      } else {
        if (!v.paused) v.pause();
        v.playbackRate = 1;
        // Paused live streams just stay where they are; on resume everyone jumps to the edge.
        if (!live && (follow || versionChanged) && Math.abs(expected - actual) > 300) {
          v.currentTime = expected / 1000;
          action = 'seek';
        }
      }
      setDebug({ expectedMs: expected, actualMs: actual, driftMs: expected - actual, action, offsetMs: clock.offsetMs });
    };
    const id = window.setInterval(tick, 250);
    return () => window.clearInterval(id);
  }, [video, clock, mode]);

  const resume = () => {
    video.current?.play().then(() => setAutoplayBlocked(false)).catch(() => setAutoplayBlocked(true));
  };

  return { autoplayBlocked, resume, debug };
}
