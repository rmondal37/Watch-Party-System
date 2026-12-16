import { Client, type IMessage } from '@stomp/stompjs';
import { WS_URL } from '../config';
import { getAuth, getDeviceId } from './session';
import { SOCIAL_TYPES, type PartyEvent, type ServerError, type Snapshot, type SocialEvent } from './types';

export interface PartyHandlers {
  onSnapshot(s: Snapshot): void;
  onPartyEvent(e: PartyEvent): void;
  onSocialEvent(e: SocialEvent): void;
  /** Error reply to one of our commands (e.g. RATE_LIMITED, HOST_ACTIVE_ELSEWHERE). */
  onError(e: ServerError): void;
  /** The server refused the connection or subscription (e.g. NOT_INVITED); we stop reconnecting. */
  onFatal(e: ServerError): void;
  onPong(clientTs: number, serverTs: number, receivedAt: number): void;
  onConnectionChange(connected: boolean): void;
}

/**
 * One STOMP connection to a WatchParty Service pod for one party.
 * On every (re)connect it re-subscribes and re-joins, so the server sends a fresh snapshot:
 * network blips, laptop sleep and pod restarts all recover the same way.
 */
export class PartyConnection {
  private client: Client;
  private pingTimer: number | undefined;

  constructor(private partyId: string, private h: PartyHandlers) {
    this.client = new Client({
      brokerURL: WS_URL,
      connectHeaders: { Authorization: `Bearer ${getAuth()?.token ?? ''}`, deviceId: getDeviceId() },
      reconnectDelay: 2000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: () => this.onConnect(),
      onStompError: (frame) => {
        const err = parseError(frame.headers['message'] ?? 'Connection refused');
        this.h.onFatal(err);
        void this.client.deactivate();
      },
      onWebSocketClose: () => {
        this.stopPing();
        this.h.onConnectionChange(false);
      },
    });
  }

  connect(): void {
    this.client.activate();
  }

  disconnect(): void {
    this.stopPing();
    void this.client.deactivate();
  }

  rejoin(): void {
    this.send('join', {});
  }

  control(action: 'START' | 'PLAY' | 'PAUSE' | 'SEEK' | 'END', positionMs?: number): void {
    this.send('control', { action, positionMs: positionMs == null ? null : Math.round(positionMs) });
  }

  chat(text: string): void {
    this.send('chat', { text });
  }

  react(emoji: string): void {
    this.send('reaction', { emoji });
  }

  private onConnect(): void {
    const json = (m: IMessage) => JSON.parse(m.body);
    this.client.subscribe('/user/queue/party', (m) => this.h.onSnapshot(json(m)));
    this.client.subscribe('/user/queue/errors', (m) => this.h.onError(json(m)));
    this.client.subscribe('/user/queue/pong', (m) => {
      const p = json(m);
      this.h.onPong(p.clientTs, p.serverTs, Date.now());
    });
    this.client.subscribe(`/topic/party.${this.partyId}`, (m) => {
      const body = json(m);
      if (SOCIAL_TYPES.has(body.type)) this.h.onSocialEvent(body as SocialEvent);
      else this.h.onPartyEvent(body as PartyEvent);
    });
    this.h.onConnectionChange(true);
    this.rejoin();
    this.startPing();
  }

  private send(command: string, body: unknown): void {
    if (!this.client.connected) return;
    this.client.publish({ destination: `/app/party.${this.partyId}.${command}`, body: JSON.stringify(body) });
  }

  private startPing(): void {
    this.stopPing();
    let quick = 0;
    const ping = () => this.send('ping', { clientTs: Date.now() });
    ping();
    // A few fast pings for a good first estimate, then one every 10s.
    this.pingTimer = window.setInterval(() => {
      ping();
      if (++quick === 4) {
        this.stopPing();
        this.pingTimer = window.setInterval(ping, 10000);
      }
    }, 300);
  }

  private stopPing(): void {
    if (this.pingTimer !== undefined) window.clearInterval(this.pingTimer);
    this.pingTimer = undefined;
  }
}

/** Server ERROR frames carry "CODE: message". */
function parseError(raw: string): ServerError {
  const m = /^([A-Z_]+):?\s*(.*)$/.exec(raw);
  return m ? { code: m[1], message: m[2] || m[1] } : { code: 'CONNECTION_REFUSED', message: raw };
}
