import { wsConnect } from 'common/ws';
import type AnalyseCtrl from './ctrl';
import type { AnalyseOpts } from './interfaces';

const cloneElement = (selector: string) =>
  document.querySelector(selector)?.cloneNode(true) as HTMLElement | undefined;

export function replay(opts: AnalyseOpts, start: (opts: AnalyseOpts) => AnalyseCtrl): AnalyseCtrl {
  let ctrl: AnalyseCtrl | undefined;

  const data = opts.data;

  opts.meta = cloneElement('.analyse__side .game__meta');
  opts.streamers = cloneElement('.analyse__side .context-streamers');
  opts.buttons = cloneElement('.analyse__side .game__buttons');
  opts.underboard = cloneElement('.analyse__underboard');
  opts.blindContent = cloneElement('.blind-content');

  const socketUrl = opts.playerId
    ? `/play/${data.game.id}${opts.playerId}/v6`
    : `/watch/${data.game.id}/${data.player.color}/v6`;

  opts.socketSend = wsConnect(socketUrl, opts.socketVersion, {
    params: {
      userTv: data.userTv?.id,
    },
    receive: (t: string, d: any) => {
      ctrl?.socket.receive(t, d);
    },
    events: {},
  }).send;

  if (location.pathname.length === 9 && data.player.user)
    history.replaceState(
      null,
      '',
      `/${data.game.id}/${data.player.color}${location.search}${location.hash}`,
    );

  ctrl = start(opts);

  return ctrl;
}

export function study(opts: AnalyseOpts, start: (opts: AnalyseOpts) => AnalyseCtrl): AnalyseCtrl {
  let ctrl: AnalyseCtrl | undefined;

  opts.streamers = cloneElement('.context-streamers');

  opts.socketSend = wsConnect(`/study/${opts.study.id}/socket/v5`, opts.socketVersion, {
    options: { reloadOnResume: true },
    receive: (t: string, d: any) => {
      ctrl?.socket.receive(t, d);
    },
  }).send;
  ctrl = start(opts);
  return ctrl;
}

export function analysis(
  opts: AnalyseOpts,
  start: (opts: AnalyseOpts) => AnalyseCtrl,
): AnalyseCtrl {
  let ctrl: AnalyseCtrl | undefined;

  opts.side = cloneElement('.analyse__side');
  opts.socketSend = wsConnect('/analysis/socket/v4', false, {
    receive: (t: string, d: any) => {
      ctrl?.socket.receive(t, d);
    },
  }).send;

  ctrl = start(opts);

  return ctrl;
}
