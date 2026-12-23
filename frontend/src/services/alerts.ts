import { API_BASE_URL } from '../config/constants';

export const canAlert = () => 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;

export const registerWorker = () =>
  navigator.serviceWorker.register(`./sw.js?api=${encodeURIComponent(API_BASE_URL)}`);

const save = (method: 'POST' | 'DELETE', endpoint: string) =>
  fetch(`${API_BASE_URL}/api/push`, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ endpoint }),
  });

const current = async () => (await navigator.serviceWorker.ready).pushManager.getSubscription();

export const alertsAreOn = async () => (await current()) !== null;

export async function turnAlertsOn(): Promise<void> {
  if ((await Notification.requestPermission()) !== 'granted') {
    throw new Error('Notifications are blocked. Allow them for this site in your browser settings, then try again.');
  }
  const { key } = await (await fetch(`${API_BASE_URL}/api/push`)).json();
  const bytes = Uint8Array.from(atob(key.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
  const subscription = await (await navigator.serviceWorker.ready).pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: bytes,
  });
  const response = await save('POST', subscription.endpoint).catch(() => null);
  if (!response?.ok) {
    await subscription.unsubscribe(); // or the page would say alerts are on when the server doesn't know
    throw new Error('Alerts could not be turned on. Try again in a minute.');
  }
}

export async function turnAlertsOff(): Promise<void> {
  const subscription = await current();
  if (!subscription) return;
  await subscription.unsubscribe();
  // If this fails, the server forgets the browser at the next alert.
  await save('DELETE', subscription.endpoint).catch(() => null);
}
