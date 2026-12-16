import { describe, expect, it } from 'vitest';
import type { Snapshot } from '../api/types';
import { applyPartyEvent, fromSnapshot } from './partyState';

const snapshot: Snapshot = {
  watchPartyId: 'p1', linkUrl: null, creatorId: 'alice', creatorName: 'Alice', host: false, mySessionId: 's-bob',
  status: 'IN_PROGRESS', playbackState: 'PLAYING', positionMs: 10_000, serverTs: 1000, stateVersion: 3,
  scheduledStartTime: '', scheduledEndTime: '', participants: [],
  video: { id: 'v', title: 'V', url: 'u', type: 'VOD', durationSec: 600 },
};

describe('applyPartyEvent', () => {
  const base = fromSnapshot(snapshot);

  it('applies newer state changes', () => {
    const s = applyPartyEvent(base, {
      type: 'PAUSE', watchPartyId: 'p1', stateVersion: 4, playbackState: 'PAUSED', status: 'IN_PROGRESS',
      positionMs: 20_000, serverTs: 2000,
    });
    expect(s.playbackState).toBe('PAUSED');
    expect(s.positionMs).toBe(20_000);
    expect(s.stateVersion).toBe(4);
  });

  it('ignores duplicates and out-of-order (older) events', () => {
    const s = applyPartyEvent(base, { type: 'PAUSE', watchPartyId: 'p1', stateVersion: 3, playbackState: 'PAUSED' });
    expect(s).toBe(base);
  });

  it('uses heartbeats of the current version as the new drift base', () => {
    const s = applyPartyEvent(base, {
      type: 'HEARTBEAT', watchPartyId: 'p1', stateVersion: 3, positionMs: 15_000, serverTs: 5000, playbackState: 'PLAYING',
    });
    expect(s.positionMs).toBe(15_000);
    expect(s.serverTs).toBe(5000);
  });

  it('drops stale heartbeats and asks for a resync on newer ones', () => {
    expect(applyPartyEvent(base, { type: 'HEARTBEAT', watchPartyId: 'p1', stateVersion: 2, positionMs: 1, serverTs: 9000 }))
      .toBe(base);
    expect(applyPartyEvent(base, { type: 'HEARTBEAT', watchPartyId: 'p1', stateVersion: 5, positionMs: 1, serverTs: 9000 })
      .needsResync).toBe(true);
  });

  it('shows the host-away countdown and the end', () => {
    const away = applyPartyEvent(base, {
      type: 'HOST_AWAY', watchPartyId: 'p1', stateVersion: 4, status: 'HOST_DISCONNECTED', playbackState: 'PAUSED',
      deadline: 99_000,
    });
    expect(away.status).toBe('HOST_DISCONNECTED');
    expect(away.deadline).toBe(99_000);
    const ended = applyPartyEvent(away, { type: 'ENDED', watchPartyId: 'p1', stateVersion: 5, status: 'ENDED', reason: 'HOST_TIMEOUT' });
    expect(ended.status).toBe('ENDED');
    expect(ended.endedReason).toBe('HOST_TIMEOUT');
  });

  it('a host session replaced by a newer one stops controlling', () => {
    const host = { ...base, isHost: true, mySessionId: 's-old' };
    expect(applyPartyEvent(host, { type: 'HOST_TAKEOVER', watchPartyId: 'p1', activeHostSessionId: 's-new' })
      .replacedElsewhere).toBe(true);
    expect(applyPartyEvent(base, { type: 'HOST_TAKEOVER', watchPartyId: 'p1', activeHostSessionId: 's-new' })
      .replacedElsewhere).toBe(false);
  });
});
