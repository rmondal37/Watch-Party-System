import { useEffect, useState, type RefObject } from 'react';

/** Current time of a <video> in ms, refreshed 4 times a second for the time display. */
export function useVideoTime(video: RefObject<HTMLVideoElement>): number {
  const [ms, setMs] = useState(0);
  useEffect(() => {
    const id = window.setInterval(() => setMs((video.current?.currentTime ?? 0) * 1000), 250);
    return () => window.clearInterval(id);
  }, [video]);
  return ms;
}
