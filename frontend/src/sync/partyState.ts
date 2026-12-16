import type { Participant, PartyEvent, PartyStatus, PlaybackState, Snapshot, Video } from '../api/types';

/** Client-side view of a party: the snapshot, kept up to date by timeline events. */
export interface PartyState {
  watchPartyId: string;
  linkUrl: string | null;
  creatorName: string;
  isHost: boolean;
  mySessionId: string;
  video: Video;
  scheduledStartTime: string;
  scheduledEndTime: string;
  status: PartyStatus;
  playbackState: PlaybackState;
  positionMs: number;
  serverTs: number;
  stateVersion: number;
  deadline: number | null;
  endedReason: string | null;
  participants: Participant[];
  /** We missed an event (saw a newer version in a heartbeat): ask the server for a fresh snapshot. */
  needsResync: boolean;
  /** The host opened this party in a newer session; this one must stop controlling. */
  replacedElsewhere: boolean;
}

export function fromSnapshot(s: Snapshot): PartyState {
  return {
    watchPartyId: s.watchPartyId,
    linkUrl: s.linkUrl,
    creatorName: s.creatorName,
    isHost: s.host,
    mySessionId: s.mySessionId,
    video: s.video,
    scheduledStartTime: s.scheduledStartTime,
    scheduledEndTime: s.scheduledEndTime,
    status: s.status,
    playbackState: s.playbackState,
    positionMs: s.positionMs,
    serverTs: s.serverTs,
    stateVersion: s.stateVersion,
    deadline: s.deadline ?? null,
    endedReason: s.endedReason ?? null,
    participants: s.participants,
    needsResync: false,
    replacedElsewhere: false,
  };
}

/**
 * Applies one event from /topic/party.{id}. Rules:
 * - state-changing events carry the full new state and a higher stateVersion: apply if newer, else ignore
 *   (duplicates and out-of-order delivery are harmless);
 * - heartbeats only refresh the position for the *current* version (drift correction for viewers);
 *   a heartbeat with a newer version means we missed something, so re-sync.
 */
export function applyPartyEvent(state: PartyState, e: PartyEvent): PartyState {
  const version = e.stateVersion ?? -1;
  switch (e.type) {
    case 'HEARTBEAT':
      if (version > state.stateVersion) return { ...state, needsResync: true };
      if (version < state.stateVersion || state.isHost || e.positionMs == null || e.serverTs == null) return state;
      if (e.serverTs <= state.serverTs) return state;
      return { ...state, positionMs: e.positionMs, serverTs: e.serverTs };
    case 'HOST_TAKEOVER':
      if (state.isHost && e.activeHostSessionId && e.activeHostSessionId !== state.mySessionId) {
        return { ...state, replacedElsewhere: true };
      }
      return state;
    default:
      if (version <= state.stateVersion) return state;
      return {
        ...state,
        status: e.status ?? state.status,
        playbackState: e.playbackState ?? state.playbackState,
        positionMs: e.positionMs ?? state.positionMs,
        serverTs: e.serverTs ?? state.serverTs,
        stateVersion: version,
        deadline: e.deadline ?? null,
        endedReason: e.reason ?? state.endedReason,
        needsResync: false,
      };
  }
}
