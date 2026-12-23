export const API_BASE_URL: string = import.meta.env.VITE_API_URL ?? '';
export const SOCKET_URL = `${API_BASE_URL.replace(/^http/, 'ws')}/ws/services`;

/** The backend's CHECK_INTERVAL_MS. One sweep of the radar takes this long. */
export const CHECK_INTERVAL = 60_000;
export const RECONNECT_DELAY = 10_000;
