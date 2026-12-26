import type { MaybeVNodes } from 'common/snabbdom';
import * as game from 'game';
import * as status from 'game/status';
import { i18n, i18nFormatCapitalized, i18nPluralSame } from 'i18n';
import { colorName } from 'shogi/color-name';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import { renderClock } from '../clock/clock-view';
import renderCorresClock from '../corres-clock/corres-clock-view';
import type RoundController from '../ctrl';
import type { Position } from '../interfaces';
import * as button from './button';
import renderExpiration from './expiration';
import { renderForecast } from './forecast';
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
  const prepaused = pausable && status.prepaused(d);
  const paused = pausable && status.paused(d);
  const submit = button.submitUsi(ctrl);
  const sealed = button.sealedUsi(ctrl);
  const ricons = loading
    ? loaderIcon
    : paused
      ? []
      : [button.abortOrResign(ctrl), ...(prepaused ? [] : button.actionsMenu(ctrl))];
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
      renderForecast(ctrl),
      ...buttons,
      h(
        'div.ricons',
        {
          class: {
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
  const toMove = d.game.player === color;
  const running = toMove && !status.paused(d);
  return h(`div.rclock.rclock-turn.rclock-${position}`, { class: { running } }, [
    toMove
      ? h(
          'div.rclock-turn__text',
          !d.player.spectator && color === d.player.color
            ? i18n('yourTurn')
            : i18nFormatCapitalized(
                'xPlays',
                colorName(
                  color,
                  isHandicap({ rules: d.game.variant.key, sfen: d.game.initialSfen }),
                ),
              ),
        )
      : renderTimeLimit(ctrl),
  ]);
}

function renderTimeLimit(ctrl: RoundController): VNode {
  const days = ctrl.data.correspondence?.daysPerTurn;
  const limit = !days
    ? i18n('unlimited')
    : days === 1
      ? i18n('oneDay')
      : i18nPluralSame('nbDays', days);
  return h('div.rclock-turn__limit', limit);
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
  h(
    `div.round__app__table${!ctrl.data.clock && (status.finished(ctrl.data) || status.aborted(ctrl.data)) ? '.no-clock' : ''}`,
  ),
  renderExpiration(ctrl),
  renderPlayer(ctrl, 'top'),
  ...(ctrl.data.player.spectator
    ? renderTableWatch(ctrl)
    : game.playableEvenPaused(ctrl.data)
      ? renderTablePlay(ctrl)
      : renderTableEnd(ctrl)),
  renderPlayer(ctrl, 'bottom'),
  ctrl.nvui ? undefined : replay.renderControls(ctrl),
  /* render clocks after players so they display on top of them in col1,
   * since they occupy the same grid cell. This is required to avoid
   * having two columns with min-content, which causes the horizontal moves
   * to overflow: it couldn't be contained in the parent anymore */
  anyClock(ctrl, 'top'),
  anyClock(ctrl, 'bottom'),
];
