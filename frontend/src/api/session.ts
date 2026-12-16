import type { User } from './types';

/**
 * Login and device identity.
 * By default both live in localStorage: one browser profile = one device = one user.
 * "Demo mode" (a checkbox on the login page) keeps them in sessionStorage instead, so every tab is a
 * separate device that can log in as a different user. Handy for demos and reviewing.
 */
interface StoredAuth {
  token: string;
  user: User;
}

const AUTH_KEY = 'wp.auth';
const DEVICE_KEY = 'wp.deviceId';

function store(): Storage {
  return sessionStorage.getItem(AUTH_KEY) || sessionStorage.getItem(DEVICE_KEY) ? sessionStorage : localStorage;
}

export function getAuth(): StoredAuth | null {
  const raw = store().getItem(AUTH_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as StoredAuth;
  } catch {
    return null;
  }
}

export function saveAuth(auth: StoredAuth, tabOnly: boolean): void {
  clearAuth();
  const target = tabOnly ? sessionStorage : localStorage;
  if (tabOnly) target.setItem(DEVICE_KEY, newDeviceId());
  target.setItem(AUTH_KEY, JSON.stringify(auth));
}

export function clearAuth(): void {
  localStorage.removeItem(AUTH_KEY);
  sessionStorage.removeItem(AUTH_KEY);
  sessionStorage.removeItem(DEVICE_KEY);
}

export function isTabOnly(): boolean {
  return store() === sessionStorage;
}

/** Stable id of this device (browser profile, or tab in demo mode). Sent on every WebSocket CONNECT. */
export function getDeviceId(): string {
  const s = store();
  let id = s.getItem(DEVICE_KEY);
  if (!id) {
    id = newDeviceId();
    s.setItem(DEVICE_KEY, id);
  }
  return id;
}

function newDeviceId(): string {
  return crypto.randomUUID();
}
