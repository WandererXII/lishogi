import { icons } from 'common/icons';
import type { MaybeVNode } from 'common/snabbdom';
import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import * as util from '../util';

function status(ctrl: RoundController): string {
  const { forecast } = ctrl;
  if (forecast.isSaved(ctrl.path)) return i18n('lineSaved');
  return forecast.canSave() ? i18n('saveLine') : i18n('playYourAnswer');
}

function news(ctrl: RoundController): string {
  const last = ctrl.lastNode();
  const byOpponent = !!last.usi && ctrl.data.game.player === ctrl.data.player.color;
  return byOpponent && ctrl.forecast.gameAdvanced()
    ? i18nFormat('opponentPlayedX', last.notation!)
    : i18n('gameHasMovedOn');
}

// away from the save button, a late click on it must not play a move
function playButton(ctrl: RoundController): MaybeVNode {
  const { forecast } = ctrl;
  const [answer] = forecast.answer();
  return answer
    ? h(
        'button.play.text',
        {
          key: 'play',
          attrs: { type: 'button', 'data-icon': icons.correct, disabled: forecast.loading },
          hook: util.bind('click', forecast.playAnswer, ctrl.redraw),
        },
        i18nFormat('playX', answer.notation!),
      )
    : null;
}

function iconButton(
  ctrl: RoundController,
  klass: string,
  icon: string,
  title: string,
  enabled: boolean,
  onclick: () => void,
): VNode {
  return h(`button.${klass}`, {
    key: klass,
    attrs: {
      type: 'button',
      'data-icon': icon,
      title,
      'aria-label': title,
      disabled: !enabled,
    },
    hook: util.bind('click', onclick, ctrl.redraw),
  });
}

export function renderForecast(ctrl: RoundController): MaybeVNode {
  const { forecast } = ctrl;
  const phase = forecast.phase();
  if (!phase) return null;
  const live = phase === 'live';
  const text = live ? status(ctrl) : news(ctrl);
  return h(
    'div.forecast',
    { key: 'forecast', attrs: { role: 'group', 'aria-label': i18n('conditionalPremoves') } },
    [
      playButton(ctrl),
      h('div.row', { key: 'row' }, [
        iconButton(
          ctrl,
          'leave',
          icons.back,
          i18n('backToGame'),
          !forecast.loading,
          forecast.leave,
        ),
        h('p', { class: { news: !live }, attrs: { title: text } }, text),
        live
          ? iconButton(
              ctrl,
              'save',
              icons.correct,
              i18n('saveLine'),
              forecast.canSave() && !forecast.loading,
              forecast.save,
            )
          : null,
      ]),
    ],
  );
}
