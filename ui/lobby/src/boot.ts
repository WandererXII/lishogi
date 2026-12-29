import { numberFormat } from 'common/number';
import { wsConnect, wsPingInterval } from 'common/ws';
import type LobbyController from './ctrl';
import type { LobbyOpts } from './interfaces';
import type { SetupKey } from './setup/ctrl';
import { Position } from './setup/util';

export default function boot(
  opts: LobbyOpts,
  start: (opts: LobbyOpts) => LobbyController,
): LobbyController {
  let ctrl: LobbyController | undefined;
  const nbRoundSpread = spreadNumber('#nb_games_in_play > strong', 8);
  const nbUserSpread = spreadNumber('#nb_connected_players > strong', 10);
  const safeDecode = (s: string | undefined): string => {
    try {
      return decodeURIComponent(s ?? '');
    } catch {
      return '';
    }
  };
  const getParameterByName = <T extends string>(name: string): T | undefined => {
    const match = RegExp(`[?&]${name}=([^&]*)`).exec(location.search);
    return match ? ((safeDecode(match[1]) || undefined) as T | undefined) : undefined;
  };

  opts.socketSend = wsConnect('/lobby/socket/v4', false, {
    options: { reloadOnResume: true },
    receive: (t: string, d: any) => {
      ctrl?.socket.receive(t, d);
    },
    events: {
      n: (_nbUsers: number, msg: any) => {
        nbUserSpread(msg.d);
        setTimeout(() => {
          nbRoundSpread(msg.r);
        }, wsPingInterval() / 2);
      },
      reload_timeline: () => {
        window.lishogi.xhr.text('GET', '/timeline').then(html => {
          const timeline = document.querySelector('.timeline');
          if (timeline) timeline.innerHTML = html;
          window.lishogi.pubsub.emit('content_loaded');
        });
      },
      featured: (o: any) => {
        const tv = document.querySelector('.lobby__tv');
        if (tv) tv.innerHTML = o.html;
        window.lishogi.pubsub.emit('content_loaded');
      },
      redirect: (e: any) => {
        ctrl?.browserTabs.gameStarted();
        ctrl?.setRedirecting();
        window.lishogi.redirect(e);
      },
      sfen: (e: any) => {
        ctrl?.gameActivity(e.id);
      },
      finishedGame: () => {
        ctrl?.gameFinish();
      },
    },
  }).send;

  opts.hookLike = getParameterByName('hook_like');
  opts.blindMode = document.body.classList.contains('blind-mode');

  ctrl = start(opts);

  const clickEvent = opts.blindMode ? 'click' : 'mousedown';

  const openSetup = (el: HTMLElement) => {
    for (const sibling of el.parentElement!.children)
      sibling.classList.toggle('active', sibling === el);
    const cls = el.classList;
    const sKey = cls.contains('config_hook')
      ? 'hook'
      : cls.contains('config_friend')
        ? 'friend'
        : 'ai';
    ctrl.setupCtrl.open(sKey);
    ctrl.redraw();
  };

  document.querySelectorAll<HTMLElement>('.lobby__start button:not(.disabled)').forEach(button => {
    button.addEventListener(clickEvent, e => {
      if (e.button !== 0) return;
      e.preventDefault();
      e.stopPropagation();
      openSetup(button);
    });
    button.addEventListener('click', e => {
      e.preventDefault();
      e.stopPropagation();
      // Enter/Space fire a click with no pointer (detail 0); mousedown already handled pointer clicks
      if (!opts.blindMode && e.detail === 0) openSetup(button);
    });
  });

  const hash = location.hash;

  if (['#ai', '#friend', '#hook'].includes(hash)) {
    const setupData: Record<string, string> = location.search
      ? location.search
          .slice(1)
          .split('&')
          .map(p => p.split('='))
          .reduce((obj, [key, value]) => ({ ...obj, [key]: safeDecode(value) }), {})
      : {};

    if (setupData.sfen) {
      setupData.position = Position.fromPosition.toString();
    } else {
      setupData.position = Position.initial.toString();
    }

    ctrl.setupCtrl.open(location.hash.slice(1) as SetupKey, setupData);

    if (location.hash === '#hook') {
      if (/time=realTime/.test(location.search)) ctrl.setTab('real_time');
      else if (/time=correspondence/.test(location.search)) ctrl.setTab('seeks');
      ctrl.redraw();
    }

    history.replaceState(null, '', '/');
  }

  return ctrl;
}

function spreadNumber(selector: string, nbSteps: number) {
  const el = document.querySelector<HTMLElement>(selector);
  if (!el) return (_nb: number) => {};
  let previous = Number.parseInt(el.getAttribute('data-count')!);
  const display = (prev: number, cur: number, it: number) => {
    el.textContent = numberFormat(
      Math.round((prev * (nbSteps - 1 - it) + cur * (it + 1)) / nbSteps),
    );
  };
  let timeouts: number[] = [];
  return (nb: number) => {
    if (!nb && nb !== 0) return;
    timeouts.forEach(clearTimeout);
    timeouts = [];
    const interv = Math.abs(wsPingInterval() / nbSteps);
    const prev = previous || nb;
    previous = nb;
    for (let i = 0; i < nbSteps; i++)
      timeouts.push(setTimeout(display.bind(null, prev, nb, i), Math.round(i * interv)));
  };
}
