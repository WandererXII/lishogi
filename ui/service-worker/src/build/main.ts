const searchParams: URLSearchParams = new URL(self.location.href).searchParams;
const assetBase: string = new URL(searchParams.get('asset-url')!, self.location.href).href;

function assetUrl(path: string): string {
  return `${assetBase}assets/${path}`;
}

function targetUrl(data: any): string {
  if (data?.fullId) return `/${data.fullId}`;
  else if (data?.threadId) return `/inbox/${data.threadId}`;
  else if (data?.challengeId) return `/${data.challengeId}`;
  else return '/';
}

// game pages end up at /<gameId>/<color> (challenges become games with the same id),
// conversations at /inbox/<username> with the display-name casing
function showsTarget(pathname: string, url: string): boolean {
  if (url.startsWith('/inbox/')) return pathname.toLowerCase() === url.toLowerCase();
  const gameId = /^\/(\w{8})(\w{4})?$/.exec(url)?.[1];
  if (gameId) return new RegExp(`^/${gameId}(\\w{4}|/(sente|gote))?$`).test(pathname);
  return pathname === url;
}

self.addEventListener('push', event => {
  const data = event.data!.json();
  const url = targetUrl(data.payload?.userData);
  // one notification per kind and target, alerting again when it replaces one
  const tag = data.tag && url !== '/' ? `${data.tag}:${url}` : data.tag;
  return event.waitUntil(
    self.registration.showNotification(data.title, {
      badge: assetUrl('logo/lishogi-mono-128.png'),
      icon: assetUrl('logo/lishogi-favicon-192.png'),
      body: data.body,
      tag,
      renotify: !!tag,
      data: data.payload,
      requireInteraction: true,
    }),
  );
});

async function handleNotificationClick(event: NotificationEvent): Promise<WindowClient | null> {
  const url = targetUrl(event.notification.data?.userData);

  // close the clicked notification and others leading to the same page
  event.notification.close();
  if (url !== '/') {
    const notifications = await self.registration.getNotifications();
    notifications.forEach(notification => {
      if (targetUrl(notification.data?.userData) === url) notification.close();
    });
  }

  const windowClients = (await self.clients.matchAll({
    type: 'window',
    includeUncontrolled: true,
  })) as ReadonlyArray<WindowClient>;

  // focus open window showing the target
  for (const client of windowClients) {
    const clientUrl = new URL(client.url, self.location.href);
    if (showsTarget(clientUrl.pathname, url) && 'focus' in client) return await client.focus();
  }

  // navigate from open homepage to url, only controlled windows can be navigated
  const controlledClients = (await self.clients.matchAll({
    type: 'window',
  })) as ReadonlyArray<WindowClient>;
  for (const client of controlledClients) {
    const clientUrl = new URL(client.url, self.location.href);
    if (clientUrl.pathname === '/') {
      const focused = await client.focus();
      return await focused.navigate(url);
    }
  }

  // open new window
  return await self.clients.openWindow(url);
}

self.addEventListener('notificationclick', e => e.waitUntil(handleNotificationClick(e)));
