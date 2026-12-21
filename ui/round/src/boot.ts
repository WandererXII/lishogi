import { makeChat } from 'chat';
import type { ChatCtrl, ChatOpts } from 'chat/interfaces';
import { startCountdown } from 'common/clock';
import { wsConnect } from 'common/ws';
import { playableEvenPaused } from 'game/game';
import type { TourPlayer } from 'game/interfaces';
import { finished } from 'game/status';
import { i18n } from 'i18n';
import type RoundController from './ctrl';
import type { RoundData, RoundOpts } from './interfaces';
import { type TourStandingCtrl, tourStandingCtrl } from './tour-standing';

export function boot(
  opts: RoundOpts,
  start: (element: HTMLElement, opts: RoundOpts) => RoundController,
): RoundController {
  const li = window.lishogi;
  const element = document.querySelector('.round__app') as HTMLElement;
  const data: RoundData = opts.data;

  let ctrl: RoundController | undefined;
  let chat: ChatCtrl | undefined;
  if (data.tournament) $('body').data('tournament-id', data.tournament.id);

  // not ideal - flashes blue/gray board
  const bodyCls = document.body.classList;
  if (data.game.isProMode && (bodyCls.contains('blue') || bodyCls.contains('gray'))) {
    bodyCls.remove('blue', 'gray');
    bodyCls.add('wood');
  }

  function startTournamentClock() {
    if (data.tournament)
      document.querySelectorAll<HTMLElement>('.game__tournament-clock .clock').forEach(clock => {
        const time = clock.querySelector('.time');
        if (time) startCountdown(time, Number(clock.dataset.time));
      });
  }
  // In a live game, players don't see spectators' lines, and spectators are told so.
  // Turned off when the game ends.
  function setChatFilter(o: Partial<ChatOpts>, d: RoundData) {
    const live = playableEvenPaused(d);
    o.playerFilter = live && !d.player.spectator;
    o.spectatorNote = live && !!d.player.spectator;
  }
  function getPresetGroup(d: RoundData) {
    if (d.player.spectator || d.opponent.ai) return;
    if (finished(d)) return 'end';
    else if (d.steps.length < 4) return 'start';
    return;
  }

  const socketUrl = opts.data.player.spectator
    ? `/watch/${data.game.id}/${data.player.color}/v6`
    : `/play/${data.game.id}${data.player.id}/v6`;

  if (data.player.version !== opts.socketVersion) {
    console.error('Socket version mismatch:', data.player.version, opts.socketVersion);
    setTimeout(() => {
      window.lishogi.xhr.text('POST', '/jsmon/playerVersion', {
        url: { v: `${window.location.pathname}:${opts.socketVersion}:${data.player.version}` },
      });
    }, 3000);
  }

  opts.socketSend = wsConnect(socketUrl, opts.socketVersion, {
    options: { reloadOnResume: true },
    params: { userTv: data.userTv?.id, flag: 'game' },
    receive(t: string, d: any) {
      ctrl?.socket.receive(t, d);
    },
    events: {
      tvSelect(o: any) {
        if (data.tv && data.tv.channel == o.channel) li.reload();
        else
          $(`.tv-channels .${o.channel} .champion`).html(
            o.player
              ? [o.player.title, o.player.name, o.player.rating].filter(x => x).join('&nbsp')
              : i18n('anonymousUser'),
          );
      },
      endData() {
        window.lishogi.xhr
          .text('GET', `${data.tv ? '/tv' : ''}/${data.game.id}/${data.player.color}/sides`)
          .then(html => {
            const $html = $(html);
            const $meta = $html.find('.game__meta');
            $meta.length && $('.game__meta').replaceWith($meta);
            $('.crosstable').replaceWith($html.find('.crosstable'));
            startTournamentClock();
            li.pubsub.emit('content_loaded');
          });
      },
      tourStanding(s: TourPlayer[]) {
        if (opts.chat?.plugin && chat) {
          (opts.chat.plugin as TourStandingCtrl).set(s);
          chat.redraw();
        }
      },
    },
  }).send;
  opts.klasses = Array.from(element.classList);

  opts.onChange = (d: RoundData) => {
    if (chat) {
      if (!d.tournament && !d.simul) chat.preset.setGroup(getPresetGroup(d));
      const wasFiltered = chat.opts.playerFilter || chat.opts.spectatorNote;
      setChatFilter(chat.opts, d);
      if (wasFiltered && !chat.opts.playerFilter && !chat.opts.spectatorNote) {
        chat.data.domVersion++;
        chat.redraw();
      }
    }
  };

  ctrl = start(element, opts);
  const chatOpts = opts.chat;
  if (chatOpts) {
    if (data.tournament?.top) {
      chatOpts.plugin = tourStandingCtrl(data.tournament.top, data.tournament.team);
      chatOpts.alwaysEnabled = true;
    } else if (!data.simul) {
      chatOpts.preset = getPresetGroup(data);
      chatOpts.parseMoves = true;
    }
    if (chatOpts.noteId && (chatOpts.noteAge || 0) < 10) chatOpts.noteText = '';

    const sentePlayer = data.player.color === 'sente' ? data.player : data.opponent;
    const gotePlayer = data.player.color === 'gote' ? data.player : data.opponent;
    (chatOpts as ChatOpts).players = {
      sente: sentePlayer.user?.id,
      gote: gotePlayer.user?.id,
    };
    setChatFilter(chatOpts as ChatOpts, data);

    chat = makeChat(chatOpts as ChatOpts);
  }
  startTournamentClock();
  $('.round__now-playing .move-on input')
    .on('change', ctrl.moveOn.toggle)
    .prop('checked', ctrl.moveOn.get());
  $('.round__now-playing .now-playing').on('click', 'a', e => {
    // no leave warning when switching to another game
    if (!e.ctrlKey && !e.metaKey && !e.shiftKey) li.properReload = true;
  });
  if (location.pathname.lastIndexOf('/round-next/', 0) === 0)
    history.replaceState(null, '', `/${data.game.id}`);

  if (location.pathname.length === 9 && data.player.user)
    history.replaceState(null, '', `/${data.game.id}/${data.player.color}`);
  else if (location.pathname.length === 13 && data.player.user)
    history.replaceState(null, '', `/${data.game.id}/${data.player.color}`);

  $('#zentog').on('click', () => li.pubsub.emit('zen'));
  li.storage.make('reload-round-tabs').listen(li.reload);

  return ctrl;
}
