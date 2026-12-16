import { API_BASE } from '../config';
import { clearAuth, getAuth, getDeviceId } from './session';
import type { LinkResolution, PartySummary, PlaybackState, User, Video } from './types';

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public fields?: Record<string, string>,
  ) {
    super(message);
  }
}

async function api<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const token = getAuth()?.token;
  let res: Response;
  try {
    res = await fetch(API_BASE + path, {
      method,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Is the API Gateway running on :8080?');
  }
  if (res.status === 401) clearAuth();
  if (!res.ok) {
    let data: { code?: string; message?: string; fields?: Record<string, string> } = {};
    try {
      data = await res.json();
    } catch {
      /* not JSON */
    }
    throw new ApiError(res.status, data.code ?? `HTTP_${res.status}`, data.message ?? res.statusText, data.fields ?? undefined);
  }
  if (res.status === 202 || res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

export const Api = {
  login: (phoneNumber: string, name: string) =>
    api<{ token: string; user: User }>('/api/auth/login', 'POST', { phoneNumber, name }),
  registerDevice: () => api<void>('/api/devices', 'POST', { deviceId: getDeviceId() }),
  videos: () => api<Video[]>('/api/stream/videos'),
  createParty: (body: { videoId: string; scheduledStartTime: string; scheduledEndTime: string; allowList: string[] }) =>
    api<{ id: string; url: string }>('/api/watchParties', 'POST', body),
  myParties: () => api<PartySummary[]>('/api/watchParties'),
  updateAllowList: (id: string, allowList: string[]) =>
    api<PartySummary>(`/api/watchParties/${id}/allowList`, 'PUT', { allowList }),
  resolveLink: (code: string) => api<LinkResolution>(`/api/links/${encodeURIComponent(code)}`),
  heartbeat: (body: { watchPartyId: string; positionMs: number; playbackState: PlaybackState; stateVersion: number }) =>
    api<void>('/api/stream/heartbeat', 'POST', body),
};
