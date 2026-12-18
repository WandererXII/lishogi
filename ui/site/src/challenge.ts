import { loadCssPath, loadLishogiScript } from 'common/assets';
import { pubsub } from './pubsub';
import { initiatingHtml } from './util';

export function challengeApp(): typeof window.lishogi.challengeApp {
  let instance: ReturnType<NonNullable<typeof window.lishogi.modules.challenge>> | undefined;
  let booted = false;
  let pending: any;
  const $toggle = $('#challenge-toggle');
  const setCount = (nb: number) => {
    $toggle.find('span').attr('data-count', nb);
  };
  $toggle.on('mouseover click', () => {
    if (instance) instance.retry();
    else load();
  });
  const load = (data?: any) => {
    if (data) pending = data;
    if (booted) return;
    booted = true;
    $('#challenge-app').html(initiatingHtml);
    loadCssPath('challenge');
    loadLishogiScript('challenge').then(
      () => {
        instance = window.lishogi.modules.challenge!({
          data: pending,
          show: () => {
            if (!$('#challenge-app').is(':visible')) $toggle.trigger('click');
          },
          setCount,
        });
        pending = undefined;
      },
      () => {
        booted = false;
        $('#challenge-app').empty();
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
    else if ($toggle.length)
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
      $toggle.trigger('click');
    },
  };
}
