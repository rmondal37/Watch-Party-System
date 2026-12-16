import type { PlaybackState } from '../api/types';

/** What the server last said about playback: the position at `serverTs`, and whether it is advancing. */
export interface PlaybackBase {
  playbackState: PlaybackState;
  positionMs: number;
  serverTs: number;
}

/** Where everyone should be at `serverNow`. This is also how a late joiner finds the right timestamp. */
export function expectedPositionMs(base: PlaybackBase, serverNow: number): number {
  if (base.playbackState !== 'PLAYING') return base.positionMs;
  return base.positionMs + Math.max(0, serverNow - base.serverTs);
}

/** Live edge of the simulated live stream (same formula as the server's PlaybackMath.liveEdge). */
export function liveEdgeMs(liveStartedAt: number, durationMs: number, serverNow: number): number {
  const sinceStart = Math.max(0, serverNow - liveStartedAt);
  return durationMs > 0 ? sinceStart % durationMs : sinceStart;
}

export type DriftAction =
  | { kind: 'none' }
  | { kind: 'rate'; rate: number }
  | { kind: 'seek'; toMs: number };

export const DRIFT = { ignoreMs: 300, seekMs: 2000, fast: 1.05, slow: 0.95 } as const;

/**
 * Small drift is ignored, medium drift is fixed by nudging the playback rate (invisible to the user),
 * large drift by a hard seek.
 */
export function driftAction(actualMs: number, expectedMs: number): DriftAction {
  const drift = expectedMs - actualMs;
  const abs = Math.abs(drift);
  if (abs < DRIFT.ignoreMs) return { kind: 'none' };
  if (abs >= DRIFT.seekMs) return { kind: 'seek', toMs: expectedMs };
  return { kind: 'rate', rate: drift > 0 ? DRIFT.fast : DRIFT.slow };
}

export function formatTime(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const mm = h > 0 ? String(m).padStart(2, '0') : String(m);
  return `${h > 0 ? h + ':' : ''}${mm}:${String(s).padStart(2, '0')}`;
}
