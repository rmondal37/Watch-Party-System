import { formatTime } from '../sync/playback';
import { useNow } from './useNow';

/** Shown to viewers while the host is disconnected: playback is paused and the party ends at `deadline`. */
export function HostAwayOverlay({ deadline, hostName, serverNow }: {
  deadline: number | null;
  hostName: string;
  serverNow: () => number;
}) {
  const now = useNow(250, serverNow);
  const left = deadline ? Math.max(0, deadline - now) : 0;
  return (
    <div className="overlay" data-testid="host-away">
      <h2>{hostName} disconnected</h2>
      <p>Playback is paused. The watch party ends in</p>
      <div className="countdown">{formatTime(left)}</div>
      <p className="muted">unless the host comes back.</p>
    </div>
  );
}
