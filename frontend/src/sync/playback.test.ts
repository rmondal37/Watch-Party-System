import { describe, expect, it } from 'vitest';
import { driftAction, expectedPositionMs, formatTime, liveEdgeMs } from './playback';

describe('expectedPositionMs (late join / drift base)', () => {
  it('stays put while paused', () => {
    expect(expectedPositionMs({ playbackState: 'PAUSED', positionMs: 5000, serverTs: 1000 }, 99_000)).toBe(5000);
  });
  it('advances with the server clock while playing', () => {
    expect(expectedPositionMs({ playbackState: 'PLAYING', positionMs: 5000, serverTs: 1000 }, 61_000)).toBe(65_000);
  });
  it('never goes backwards if clocks disagree', () => {
    expect(expectedPositionMs({ playbackState: 'PLAYING', positionMs: 5000, serverTs: 10_000 }, 9000)).toBe(5000);
  });
});

describe('liveEdgeMs', () => {
  it('matches the server formula (loops over the duration)', () => {
    expect(liveEdgeMs(0, 100_000, 30_000)).toBe(30_000);
    expect(liveEdgeMs(0, 100_000, 250_000)).toBe(50_000);
  });
});

describe('driftAction', () => {
  it('ignores small drift', () => expect(driftAction(10_000, 10_200)).toEqual({ kind: 'none' }));
  it('speeds up when behind', () => expect(driftAction(10_000, 11_000)).toEqual({ kind: 'rate', rate: 1.05 }));
  it('slows down when ahead', () => expect(driftAction(11_000, 10_000)).toEqual({ kind: 'rate', rate: 0.95 }));
  it('seeks on large drift', () => expect(driftAction(10_000, 20_000)).toEqual({ kind: 'seek', toMs: 20_000 }));
});

describe('formatTime', () => {
  it('formats m:ss and h:mm:ss', () => {
    expect(formatTime(65_000)).toBe('1:05');
    expect(formatTime(3_725_000)).toBe('1:02:05');
  });
});
