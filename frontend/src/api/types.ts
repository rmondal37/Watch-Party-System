export type PartyStatus = 'SCHEDULED' | 'IN_PROGRESS' | 'HOST_DISCONNECTED' | 'ENDED';
export type PlaybackState = 'PLAYING' | 'PAUSED';
export type VideoType = 'VOD' | 'LIVE';

export interface Video {
  id: string;
  title: string;
  url: string;
  type: VideoType;
  durationSec: number;
  liveStartedAt?: number;
  thumbnailUrl?: string;
}

export interface User {
  id: string;
  phoneNumber: string;
  name: string;
}

export interface Participant {
  userId: string;
  name: string;
  host: boolean;
  devices: number;
}

/** Sent to one session when it joins; see watchparty-service Snapshot.java. */
export interface Snapshot {
  watchPartyId: string;
  linkUrl: string | null;
  creatorId: string;
  creatorName: string;
  host: boolean;
  mySessionId: string;
  status: PartyStatus;
  playbackState: PlaybackState;
  positionMs: number;
  serverTs: number;
  stateVersion: number;
  deadline?: number | null;
  endedReason?: string | null;
  scheduledStartTime: string;
  scheduledEndTime: string;
  video: Video;
  participants: Participant[];
}

export type PartyEventType =
  | 'HEARTBEAT' | 'START' | 'PLAY' | 'PAUSE' | 'SEEK'
  | 'HOST_AWAY' | 'HOST_BACK' | 'HOST_TAKEOVER' | 'ENDED';

/** Timeline event from the elapsed_timestamp topic; see common PartyEvent.java. */
export interface PartyEvent {
  type: PartyEventType;
  watchPartyId: string;
  positionMs?: number;
  playbackState?: PlaybackState;
  status?: PartyStatus;
  stateVersion?: number;
  serverTs?: number;
  deadline?: number;
  reason?: string;
  activeHostSessionId?: string;
  senderUserId?: string;
}

export type SocialEventType = 'CHAT' | 'REACTION' | 'PRESENCE';

export interface SocialEvent {
  type: SocialEventType;
  id: string;
  watchPartyId: string;
  userId?: string;
  name?: string;
  text?: string;
  emoji?: string;
  participants?: Participant[];
  serverTs: number;
}

export interface PartySummary {
  id: string;
  videoId: string;
  videoTitle: string;
  videoType: VideoType | null;
  status: PartyStatus;
  host: boolean;
  creatorName: string;
  scheduledStartTime: string;
  scheduledEndTime: string;
  url: string | null;
  allowList: string[] | null;
  endedReason: string | null;
}

export interface LinkResolution {
  watchPartyId: string;
  status: PartyStatus;
  host: boolean;
  creatorName: string;
  videoTitle: string;
  scheduledStartTime: string;
  scheduledEndTime: string;
}

export interface ServerError {
  code: string;
  message: string;
}

export const SOCIAL_TYPES: ReadonlySet<string> = new Set(['CHAT', 'REACTION', 'PRESENCE']);
export const EMOJIS = ['😂', '❤️', '🔥', '👏', '😮', '😢', '🎉', '👍'] as const;
