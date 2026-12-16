/**
 * Where the browser talks to.
 * - REST always goes through the API Gateway (HLD: Client -> API Gateway).
 * - The WebSocket goes straight to one WatchParty Service pod (HLD: User -> WatchParty Service).
 *   Add `?pod=8083` to any URL to put this tab on pod B (remembered for the tab), to demo multi-pod sync.
 */
const params = new URLSearchParams(window.location.search);
const podParam = params.get('pod');
if (podParam && /^\d{2,5}$/.test(podParam)) {
  sessionStorage.setItem('wp.pod', podParam);
}
const pod = sessionStorage.getItem('wp.pod');

export const API_BASE: string = import.meta.env.VITE_API_BASE ?? 'http://localhost:8080';
export const WS_URL: string = pod
  ? `ws://localhost:${pod}/ws`
  : (import.meta.env.VITE_WS_URL ?? 'ws://localhost:8081/ws');

/** Host player reports its position this often (HLD: Streaming Platform -> Kafka elapsed_timestamp). */
export const HEARTBEAT_MS = 3000;
/** Shows sync internals under the player when the URL has ?debug=1. */
export const DEBUG = params.get('debug') === '1' || sessionStorage.getItem('wp.debug') === '1';
if (params.get('debug') === '1') sessionStorage.setItem('wp.debug', '1');
