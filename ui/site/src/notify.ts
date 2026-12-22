import { loadCssPath, loadLishogiScript } from 'common/assets';
import { pubsub } from './pubsub';
import { storage } from './storage';
import { initiatingHtml } from './util';

export function notifyApp(): typeof window.lishogi.notifyApp {
  let instance: any;
  let booted: boolean;
  let pending: { data: any; incoming?: boolean } | undefined;
  const toggle = document.getElementById('notify-toggle');
  const app = document.getElementById('notify-app');
  const setCount = (nb: number) =>
    toggle?.querySelector('span')?.setAttribute('data-count', `${nb}`);
  const isVisible = () => !!document.getElementById('notify-app')?.getClientRects().length;
  const permissionChanged = () => {
    if (instance) instance.redraw();
  };

  if ('permissions' in navigator)
    navigator.permissions.query({ name: 'notifications' }).then(perm => {
      perm.onchange = permissionChanged;
    });

  const load = (data?: any, incoming?: boolean) => {
    if (data) pending = { data, incoming };
    if (booted) return;
    booted = true;
    if (app) app.innerHTML = initiatingHtml;
    loadCssPath('notify');
    loadLishogiScript('notify').then(
      () => {
        instance = window.lishogi.modules.notify!({
          data: pending?.data,
          incoming: pending?.incoming,
          isVisible: isVisible,
          setCount,
          setNotified(until: number) {
            window.lishogi.xhr.text('POST', '/notify/read', { url: { until } }).catch(() => {});
          },
        });
        pending = undefined;
      },
      () => {
        booted = false;
        if (app) app.innerHTML = '';
      },
    );
  };

  // live snapshots are not resent after a reconnect
  let disconnected = false;
  pubsub.on('socket.close', () => {
    disconnected = true;
  });
  pubsub.on('socket.open', () => {
    if (!disconnected) return;
    disconnected = false;
    if (instance) instance.loadPage(instance.data()?.pager.currentPage || 1);
    else if (!booted)
      window.lishogi.xhr
        .json('GET', '/notify')
        .then((d: any) => {
          if (!instance && !booted) setCount(d.unread);
        })
        .catch(() => {});
  });

  // the controller handles this once loaded
  storage.make('notify-read-all').listen(() => {
    if (!instance) setCount(0);
  });

  toggle?.addEventListener('mouseover', () => load());
  toggle?.addEventListener('click', () => {
    load();
    if ('Notification' in window) Notification.requestPermission(() => permissionChanged());
    setTimeout(() => {
      if (instance && isVisible()) instance.setVisible();
    }, 200);
  });

  return {
    update(data: any, incoming: boolean) {
      if (!instance) load(data, incoming);
      else instance.update(data, incoming);
    },
    setMsgRead(user: string) {
      if (!instance) load();
      else instance.setMsgRead(user);
    },
  };
}
