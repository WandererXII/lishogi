import { icons } from 'common/icons';
import type { MaybeVNodes } from 'common/snabbdom';
import * as game from 'game';
import * as status from 'game/status';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { isHandicap } from 'shogiops/handicaps';
import { h } from 'snabbdom';
import { renderClock } from '../clock/clock-view';
import renderCorresClock from '../corres-clock/corres-clock-view';
import type RoundController from '../ctrl';
import type { Position } from '../interfaces';
import * as button from './button';
import renderExpiration from './expiration';
import * as replay from './replay';
import * as renderUser from './user';

function renderPlayer(ctrl: RoundController, position: Position) {
  const player = ctrl.playerAt(position);
  return ctrl.nvui ? undefined : renderUser.userHtml(ctrl, player, position);
}

const isLoading = (ctrl: RoundController): boolean => ctrl.loading || ctrl.redirecting;

const loader = () => h('i.ddloader');

// hidden buttons assure correct height, one on each side so loader is in the center
const loaderIcon = [button.hidden(), h('div.icon-loader', loader()), button.hidden()];

function renderTableWith(ctrl: RoundController, buttons: MaybeVNodes): MaybeVNodes {
  return [replay.render(ctrl), buttons.find(x => !!x) ? h('div.rcontrols', buttons) : null];
}

export const renderTableEnd = (ctrl: RoundController): MaybeVNodes => {
  return renderTableWith(ctrl, [
    isLoading(ctrl) ? loader() : button.backToTournament(ctrl) || button.followUp(ctrl),
  ]);
};

export const renderTableWatch = (ctrl: RoundController): MaybeVNodes => {
  return renderTableWith(ctrl, [
    isLoading(ctrl)
      ? loader()
      : game.playableEvenPaused(ctrl.data)
        ? undefined
        : button.watcherFollowUp(ctrl),
  ]);
};

export const renderTablePlay = (ctrl: RoundController): MaybeVNodes => {
  const d = ctrl.data;
  const loading = isLoading(ctrl);
  const pausable = ctrl.showPauseButton();
  // both agreed to adjourn: the game is still playable, only resigning stays available
  const prepaused = pausable && status.prepaused(ctrl.data);
  const paused = pausable && (status.paused(ctrl.data) || prepaused);
  const resignIcon = ctrl.resignConfirm
    ? button.resignConfirm(ctrl)
    : button.standard(
        ctrl,
        game.resignable,
        icons.surrender,
        i18n('resign'),
        'resign-confirm.fbt-red',
        () => ctrl.resign(true),
      );
  const submit = button.submitUsi(ctrl);
  const sealed = button.sealedUsi(ctrl);
  const ricons = loading
    ? loaderIcon
    : paused
      ? prepaused
        ? [resignIcon]
        : []
      : [
          game.abortable(d)
            ? button.standard(ctrl, undefined, icons.cancel, i18n('abortGame'), 'abort')
            : button.standard(
                ctrl,
                game.takebackable,
                icons.back,
                i18n('proposeATakeback'),
                'takeback-yes',
                ctrl.takebackYes,
              ),
          ctrl.showImpasseButton() ? button.impasse(ctrl) : null,
          ctrl.showDrawButton()
            ? ctrl.drawConfirm
              ? button.drawConfirm(ctrl)
              : button.standard(
                  ctrl,
                  ctrl.canOfferDraw,
                  icons.draw,
                  i18n('offerDraw'),
                  'draw-yes',
                  () => ctrl.offerDraw(true),
                )
            : null,
          pausable && game.adjournableEvent(d)
            ? ctrl.pauseConfirm
              ? button.pauseConfirm(ctrl)
              : button.standard(
                  ctrl,
                  ctrl.canOfferPause,
                  icons.pause,
                  i18n('offerAdjournment'),
                  'pause-yes',
                  () => ctrl.offerPause(true),
                )
            : null,
          button.forecast(ctrl),
          resignIcon,
        ];
  const buttons: MaybeVNodes = loading
    ? []
    : submit
      ? [submit]
      : sealed
        ? [sealed, button.opponentGone(ctrl)]
        : [
            button.resume(ctrl),
            button.opponentGone(ctrl),
            button.cancelDrawOffer(ctrl),
            button.cancelPauseOffer(ctrl),
            button.answerOpponentDrawOffer(ctrl),
            button.answerOpponentPauseOffer(ctrl),
            button.cancelTakebackProposition(ctrl),
            button.answerOpponentTakebackProposition(ctrl),
          ];
  return [
    replay.render(ctrl),
    h('div.rcontrols', [
      ...buttons,
      h(
        'div.ricons',
        {
          class: {
            confirm: !!(ctrl.drawConfirm || ctrl.resignConfirm || ctrl.pauseConfirm),
            empty: ricons.length === 0,
          },
        },
        ricons,
      ),
    ]),
  ];
};

function whosTurn(ctrl: RoundController, color: Color, position: Position) {
  const d = ctrl.data;
  if (status.finished(d) || status.aborted(d)) return;
  return h(`div.rclock.rclock-turn.rclock-${position}`, [
    d.game.player === color
      ? h(
          'div.rclock-turn__text',
          d.player.spectator
            ? i18nFormatCapitalized(
                'xPlays',
                colorName(
                  d.game.player,
                  isHandicap({ rules: d.game.variant.key, sfen: d.game.initialSfen }),
                ),
              )
            : d.game.player === d.player.color
              ? i18n('yourTurn')
              : i18n('waitingForOpponent'),
        )
      : null,
  ]);
}

function showCorresClock(ctrl: RoundController): boolean {
  return (
    !!ctrl.data.correspondence &&
    ctrl.data.game.plies > 1 &&
    !(ctrl.data.game.status.id > status.ids.paused)
  );
}

function anyClock(ctrl: RoundController, position: Position) {
  const player = ctrl.playerAt(position);
  if (ctrl.clock) return renderClock(ctrl, player, position);
  else if (showCorresClock(ctrl))
    return renderCorresClock(ctrl.corresClock!, player.color, position, ctrl.data.game.player);
  else return whosTurn(ctrl, player.color, position);
}

export const renderTable = (ctrl: RoundController): MaybeVNodes => [
  h(`div.round__app__table${!ctrl.data.clock && !showCorresClock(ctrl) ? '.no-clock' : ''}`),
  renderExpiration(ctrl),
  renderPlayer(ctrl, 'top'),
  ...(ctrl.data.player.spectator
    ? renderTableWatch(ctrl)
    : game.playableEvenPaused(ctrl.data)
      ? renderTablePlay(ctrl)
      : renderTableEnd(ctrl)),
  renderPlayer(ctrl, 'bottom'),
  /* render clocks after players so they display on top of them in col1,
   * since they occupy the same grid cell. This is required to avoid
   * having two columns with min-content, which causes the horizontal moves
   * to overflow: it couldn't be contained in the parent anymore */
  anyClock(ctrl, 'top'),
  anyClock(ctrl, 'bottom'),
];
