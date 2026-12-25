import { icons } from 'common/icons';
import type { MaybeVNode } from 'common/snabbdom';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import * as util from '../util';

interface Action {
  klass: string;
  icon: string;
  label: string;
  note?: string;
  onclick: () => void;
}

function button(ctrl: RoundController, { klass, icon, label, note, onclick }: Action): VNode {
  return h(
    `button.fbt.text.${klass}`,
    {
      key: klass,
      attrs: { type: 'button', 'data-icon': icon, disabled: ctrl.forecast.loading },
      hook: util.bind('click', onclick, ctrl.redraw),
    },
    h('span', [label, note ? h('small', note) : null]),
  );
}

function message(ctrl: RoundController): MaybeVNode {
  const { forecast } = ctrl;
  if (forecast.phase() === 'live')
    return forecast.canSave() || forecast.isSaved(ctrl.path)
      ? null
      : h('p', i18n('playVariationToCreateConditionalPremoves'));
  const last = ctrl.lastNode();
  const byOpponent = !!last.usi && ctrl.data.game.player === ctrl.data.player.color;
  return h(
    'p.moved-on',
    byOpponent && forecast.gameAdvanced()
      ? i18nFormat('opponentPlayedX', last.notation!)
      : i18n('gameHasMovedOn'),
  );
}

function action(ctrl: RoundController): MaybeVNode {
  const { forecast } = ctrl;
  const [answer] = forecast.answer();
  if (answer)
    return button(ctrl, {
      klass: 'answer',
      icon: icons.correct,
      label: i18nFormat('playX', answer.notation!),
      note: forecast.savesWithAnswer() ? i18nPluralSame('andSaveNbPremoveLines', 1) : undefined,
      onclick: forecast.playAnswer,
    });
  if (forecast.canSave())
    return button(ctrl, {
      klass: 'save',
      icon: icons.createNew,
      label: i18n('addCurrentVariation'),
      onclick: forecast.save,
    });
  return null;
}

export function renderForecast(ctrl: RoundController): MaybeVNode {
  const phase = ctrl.forecast.phase();
  if (!phase) return null;
  return h('div.forecast', { class: { 'game-moved': phase !== 'live' } }, [
    h('strong.title.text', util.justIcon(icons.pencil), i18n('conditionalPremoves')),
    message(ctrl),
    action(ctrl),
    button(ctrl, {
      klass: 'leave',
      icon: icons.back,
      label: i18n('backToGame'),
      onclick: ctrl.forecast.leave,
    }),
    // last, not to end up under the pointer after saving
    phase === 'live' && ctrl.forecast.isSaved(ctrl.path)
      ? button(ctrl, {
          klass: 'delete',
          icon: icons.trashBin,
          label: i18n('delete'),
          onclick: () => ctrl.forecast.remove(ctrl.path),
        })
      : null,
  ]);
}
