import { loadCssPath, loadLishogiScript } from 'common/assets';
import { pubsub } from './pubsub';
import { initiatingHtml } from './util';

export function challengeApp(): typeof window.lishogi.challengeApp {
  let instance: ReturnType<NonNullable<typeof window.lishogi.modules.challenge>> | undefined;
  let booted = false;
  let pending: any;
  const toggle = document.getElementById('challenge-toggle');
  const app = document.getElementById('challenge-app');
  const setCount = (nb: number) => {
    toggle?.querySelector('span')?.setAttribute('data-count', `${nb}`);
  };
  for (const event of ['mouseover', 'click'])
    toggle?.addEventListener(event, () => {
      if (instance) instance.retry();
      else load();
    });
  const load = (data?: any) => {
    if (data) pending = data;
    if (booted) return;
    booted = true;
    if (app) app.innerHTML = initiatingHtml;
    loadCssPath('challenge');
    loadLishogiScript('challenge').then(
      () => {
        instance = window.lishogi.modules.challenge!({
          data: pending,
          show: () => {
            if (!document.getElementById('challenge-app')?.getClientRects().length) toggle?.click();
          },
          setCount,
        });
        pending = undefined;
      },
      () => {
        booted = false;
        if (app) app.innerHTML = '';
      },
    );
  };

  // snapshots are only sent on changes, so catch up on what a disconnect missed
  let disconnected = false;
  pubsub.on('socket.close', () => {
    disconnected = true;
  });
  pubsub.on('socket.open', () => {
    if (!disconnected) return;
    disconnected = false;
    if (instance) instance.reload();
    else if (booted) pending = undefined;
    else if (toggle)
      window.lishogi.xhr
        .json('GET', '/challenge')
        .then((d: any) => {
          if (booted) return;
          if (d.in.length) load(d);
          else setCount(0);
        })
        .catch(() => {});
  });

  return {
    update: data => {
      if (!instance) load(data);
      else instance.update(data);
    },
    open: () => {
      toggle?.click();
    },
  };
}
