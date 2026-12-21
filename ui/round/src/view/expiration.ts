import type { MaybeVNode } from 'common/snabbdom';
import { isPlayerTurn, playable } from 'game/game';
import { i18nPluralSame, i18nVdomPlural } from 'i18n';
import { h } from 'snabbdom';
import type RoundController from '../ctrl';

let rang = false;

function countdown(ctrl: RoundController, onLowTime?: () => void) {
  const d = playable(ctrl.data) && ctrl.data.expiration;
  if (!d) return;
  const timeLeft = Math.max(0, d.movedAt - Date.now() + d.millisToMove);
  const myTurn = isPlayerTurn(ctrl.data);
  const emerg = myTurn && timeLeft < 8000;
  if (!rang && emerg) {
    window.lishogi.sound.play('low-time');
    rang = true;
    onLowTime?.();
  }
  return { secondsLeft: Math.floor(timeLeft / 1000), myTurn, emerg };
}

export function expirationText(ctrl: RoundController, onLowTime?: () => void): string | undefined {
  const c = countdown(ctrl, onLowTime);
  return c && i18nPluralSame('nbSecondsToPlayTheFirstMove', c.secondsLeft);
}

export default function (ctrl: RoundController): MaybeVNode {
  const c = countdown(ctrl);
  if (!c) return;
  const { secondsLeft, myTurn, emerg } = c;
  const side = myTurn != ctrl.flip ? 'bottom' : 'top';
  return h(
    `div.expiration.expiration-${side}`,
    {
      class: {
        emerg,
        'bar-glider': myTurn,
      },
    },
    i18nVdomPlural('nbSecondsToPlayTheFirstMove', secondsLeft, h('strong', `${secondsLeft}`)),
  );
}
