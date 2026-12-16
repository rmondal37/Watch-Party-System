/**
 * Estimates (server clock - this device's clock) from ping round trips, NTP style.
 * Each sample assumes the server answered halfway through the round trip; samples with the
 * shortest round trip are the most accurate, so we take the median offset of the best few.
 */
export interface ClockSample {
  rttMs: number;
  offsetMs: number;
}

export function sampleFromPong(clientSentMs: number, serverTs: number, clientReceivedMs: number): ClockSample {
  const rttMs = Math.max(0, clientReceivedMs - clientSentMs);
  return { rttMs, offsetMs: serverTs - (clientSentMs + rttMs / 2) };
}

export function estimateOffset(samples: ClockSample[], best = 5): number {
  if (samples.length === 0) return 0;
  const offsets = [...samples]
    .sort((a, b) => a.rttMs - b.rttMs)
    .slice(0, best)
    .map((s) => s.offsetMs)
    .sort((a, b) => a - b);
  const mid = Math.floor(offsets.length / 2);
  return offsets.length % 2 ? offsets[mid] : (offsets[mid - 1] + offsets[mid]) / 2;
}

/** Keeps the last 20 samples and exposes the current estimate. */
export class ClockSync {
  private samples: ClockSample[] = [];
  offsetMs = 0;

  add(sample: ClockSample): void {
    this.samples.push(sample);
    if (this.samples.length > 20) this.samples.shift();
    this.offsetMs = estimateOffset(this.samples);
  }

  serverNow(): number {
    return Date.now() + this.offsetMs;
  }
}
