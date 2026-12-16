import { useEffect, useState } from 'react';

/** Re-renders every `ms` and returns the current time (optionally corrected to the server clock). */
export function useNow(ms = 1000, now: () => number = Date.now): number {
  const [t, setT] = useState(now());
  useEffect(() => {
    const id = window.setInterval(() => setT(now()), ms);
    return () => window.clearInterval(id);
  }, [ms, now]);
  return t;
}
