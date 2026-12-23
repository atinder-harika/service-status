// Runs in the background, also when the page is closed. A push message is empty: this asks the API what is down.
const API = new URL(self.location.href).searchParams.get('api') ?? '';

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()));

self.addEventListener('push', (event) => event.waitUntil(showStatus()));

async function showStatus() {
  let title = 'A service went down';
  let body = 'Open the radar to see which one.';
  try {
    const response = await fetch(`${API}/api/services`, { cache: 'no-store', signal: AbortSignal.timeout(8000) });
    const groups = await response.json();
    const down = groups.flatMap((group) => group.checks).filter((c) => c.currentStatus === 'Down').map((c) => c.name);
    if (down.length === 0) {
      title = 'All services are up';
      body = 'You get a message here when one goes down.';
    } else {
      title = down.length === 1 ? `${down[0]} is down` : `${down.length} services are down`;
      body = down.length === 1 ? 'Open the radar to follow it.' : down.join(', ');
    }
  } catch {
    // Offline or the API is unreachable: the general message above is still true enough to show.
  }
  await self.registration.showNotification(title, { body, icon: 'icon-192.png', tag: 'status', renotify: true });
}

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(
    self.clients.matchAll({ type: 'window' }).then((pages) => (pages[0] ? pages[0].focus() : self.clients.openWindow('./'))),
  );
});
