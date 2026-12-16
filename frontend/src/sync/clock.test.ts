import { describe, expect, it } from 'vitest';
import { ClockSync, estimateOffset, sampleFromPong } from './clock';

describe('clock sync', () => {
  it('assumes the server answered halfway through the round trip', () => {
    // sent at 1000, server says 6050, received at 1100 -> rtt 100, offset 6050 - 1050 = 5000
    expect(sampleFromPong(1000, 6050, 1100)).toEqual({ rttMs: 100, offsetMs: 5000 });
  });
  it('trusts the fastest round trips (median of best 5)', () => {
    const samples = [
      { rttMs: 10, offsetMs: 100 }, { rttMs: 12, offsetMs: 102 }, { rttMs: 11, offsetMs: 98 },
      { rttMs: 15, offsetMs: 101 }, { rttMs: 14, offsetMs: 99 }, { rttMs: 900, offsetMs: 600 },
    ];
    expect(estimateOffset(samples)).toBe(100);
  });
  it('defaults to 0 with no samples', () => {
    expect(new ClockSync().offsetMs).toBe(0);
  });
});
