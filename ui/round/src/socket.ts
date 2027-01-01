import { loadCssPath } from 'common/assets';
import { icons } from 'common/icons';
import { modalJs } from 'common/modal';
import notify from 'common/notification';
import throttle from 'common/throttle';
import { wsVersion } from 'common/ws';
import * as game from 'game';
import type { Simul } from 'game/interfaces';
import { i18n, i18nFormat } from 'i18n';
import type RoundController from './ctrl';
import type { RoundData, Untyped } from './interfaces';
import * as xhr from './xhr';

const li = window.lishogi;

export interface RoundSocket extends Untyped {
  send: Socket.Send;
  moreTime(): void;
  outoftime(): void;
  berserk(): void;
  versionCheck(): void;
  sendLoading(typ: string, data?: any): void;
  receive(typ: string, data: any): boolean;
}

interface SimulScore {
  id: string;
  wins: number;
  draws: number;
  losses: number;
  ongoing: number;
}

interface Incoming {
  t: string;
  d: any;
}

interface Handlers {
  [key: string]: (data: any) => void;
}

type Callback = (...args: any[]) => void;

function backoff(delay: number, factor: number, callback: Callback): Callback {
  let timer: number | undefined;
  let lastExec = 0;

  return function (this: any, ...args: any[]): void {
    const self: any = this;
    const elapsed = performance.now() - lastExec;

    function exec() {
      timer = undefined;
      lastExec = performance.now();
      delay *= factor;
      callback.apply(self, args);
    }

    if (timer) clearTimeout(timer);

    if (elapsed > delay) exec();
    else timer = setTimeout(exec, delay - elapsed);
  };
}

export function make(send: Socket.Send, ctrl: RoundController): RoundSocket {
  function reload(o: Incoming, isRetry?: boolean) {
    // avoid reload if possible!
    if (o?.t) {
      ctrl.setLoading(false);
      handlers[o.t](o.d);
    } else
      xhr.reload(ctrl).then((data: RoundData) => {
        const v = wsVersion();
        if (v !== false && v > data.player.version) {
          // race condition! try to reload again
          if (isRetry) li.reload();
          // give up and reload the page
          else reload(o, true);
        } else ctrl.reload(data);
      });
  }

  const handlers: Handlers = {
    takebackOffers(o) {
      ctrl.setLoading(false);
      ctrl.data.player.proposingTakeback = o[ctrl.data.player.color];
      ctrl.data.opponent.proposingTakeback = o[ctrl.data.opponent.color];
      if (ctrl.data.opponent.proposingTakeback) notify(i18n('yourOpponentProposesATakeback'));
      ctrl.redraw();
    },
    usi: ctrl.apiUsi,
    reload,
    redirect: ctrl.setRedirecting,
    clockInc(o) {
      if (ctrl.clock) {
        ctrl.clock.addTime(o.color, o.time, o.periods);
        ctrl.moveTimes.addTime(o.color, o.time);
        ctrl.redraw();
      }
    },
    cclock(o) {
      if (ctrl.corresClock) {
        ctrl.corresClock.update(o.sente, o.gote);
        ctrl.moveTimes.startTurn();
        ctrl.redraw();
      }
    },
    crowd(o) {
      game.setOnGame(ctrl.data, 'sente', o.sente);
      game.setOnGame(ctrl.data, 'gote', o.gote);
      ctrl.redraw();
    },
    endData: ctrl.endWithData,
    analysisProgress: ctrl.postGame.onAnalysisProgress,
    rematchOffer(by: Color | null) {
      ctrl.challengeRematched = false;
      ctrl.data.player.offeringRematch = by === ctrl.data.player.color;
      ctrl.data.opponent.offeringRematch = by === ctrl.data.opponent.color;
      // spectators keep the offer state (their table renders no rematch controls), but aren't notified
      if (ctrl.data.opponent.offeringRematch && !ctrl.data.player.spectator)
        notify(i18n('yourOpponentWantsToPlayANewGameWithYou'));
      ctrl.redraw();
    },
    rematchTaken(nextId: string) {
      ctrl.data.game.rematch = nextId;
      if (!ctrl.data.player.spectator) ctrl.setLoading(true);
      else ctrl.redraw();
    },
    drawOffer(by: Color | null) {
      ctrl.data.player.offeringDraw = by === ctrl.data.player.color;
      ctrl.data.opponent.offeringDraw = by === ctrl.data.opponent.color;
      if (ctrl.data.player.offeringDraw) ctrl.data.player.lastDrawOffer = ctrl.data.game.plies;
      if (ctrl.data.opponent.offeringDraw) notify(i18n('yourOpponentOffersADraw'));
      ctrl.redraw();
    },
    pauseOffer(by: Color | null) {
      if (by) {
        const fromOp = by === ctrl.data.opponent.color;
        if (fromOp) ctrl.data.opponent.offeringPause = true;
        else ctrl.data.player.offeringPause = true;
        if (fromOp && !ctrl.data.player.offeringPause)
          notify(i18n('yourOpponentOffersAnAdjournment'));
      } else ctrl.data.player.offeringPause = ctrl.data.opponent.offeringPause = !!by;
      ctrl.redraw();
    },
    resumeOffer(by: Color | null) {
      ctrl.data.player.offeringPause = ctrl.data.opponent.offeringPause = false;
      ctrl.data.player.offeringResume = by === ctrl.data.player.color;
      ctrl.data.opponent.offeringResume = by === ctrl.data.opponent.color;
      if (ctrl.data.opponent.offeringResume) notify(i18n('yourOpponentProposesResumption'));
      ctrl.redraw();
    },
    berserk(color: Color) {
      ctrl.setBerserk(color);
    },
    gone: ctrl.setGone,
    goneIn: ctrl.setGone,
    simulPlayerMove(gameId: string) {
      if (
        ctrl.opts.userId &&
        ctrl.data.simul &&
        ctrl.opts.userId == ctrl.data.simul.hostId &&
        gameId !== ctrl.data.game.id &&
        ctrl.moveOn.get()
      ) {
        ctrl.simulPlayerMoved = true;
        if (!game.isPlayerTurn(ctrl.data)) {
          ctrl.setRedirecting();
          // todo - add capture info
          window.lishogi.sound.move();
          window.lishogi.properReload = true;
          location.href = `/${gameId}`;
        }
      }
    },
    simulScore(score: SimulScore) {
      if (ctrl.data.simul?.id !== score.id) return;
      const set = (cls: string, text: string) => {
        const el = document.querySelector(`.round__now-playing .simul .${cls}`);
        if (el) el.textContent = text;
      };
      set('win', i18nFormat('nbWinsShort', score.wins));
      set('draw', i18nFormat('nbDrawsShort', score.draws));
      set('loss', i18nFormat('nbLossesShort', score.losses));
      set('ongoing', i18nFormat('nbOngoingShort', score.ongoing));
    },
    simulEnd(simul: Simul) {
      loadCssPath('misc.modal');
      modalJs({
        content: `
        <div class="simul-complete">
          <div class="title">
            ${i18n('simulComplete')}
          </div>
          <div data-icon="${icons.simul}"></div>
          <a class="button" href="/simul/${simul.id}">
            ${i18n('backToSimul')}
          </a>
        </div>`,
      });
    },
    postGameStudy(studyId: string) {
      ctrl.data.game.postGameStudy = studyId;
      ctrl.postGameStudyOffer = true;
      ctrl.redraw();
    },
  };

  li.pubsub.on('ab.rep', n => send('rep', { n }));

  return {
    send,
    moreTime: throttle(300, () => send('moretime')),
    outoftime: backoff(500, 1.1, () => send('flag', ctrl.data.game.player)),
    berserk: throttle(200, () => send('berserk', null, { ackable: true })),
    versionCheck: throttle(300, () => send('version_check')),
    sendLoading(typ: string, data?: any) {
      ctrl.setLoading(true);
      send(typ, data);
    },
    receive(typ: string, data: any): boolean {
      if (handlers[typ]) {
        handlers[typ](data);
        return true;
      }
      return false;
    },
    reload,
  };
}
