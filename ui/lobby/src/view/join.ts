import { modal } from 'common/modal';
import { getPerfIcon } from 'common/perf-icons';
import { bind, dataIcon } from 'common/snabbdom';
import { i18n, i18nFormat } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { colonSymbol } from 'i18n/util';
import { colorName } from 'shogi/color-name';
import { rankFromRating } from 'shogi/rank';
import { usernameVNodes } from 'shogi/username';
import { type Hooks, h, type VNode } from 'snabbdom';
import type LobbyController from '../ctrl';
import type { Hook, Seek } from '../interfaces';
import { handicapText, isHook, timeText } from '../util';

export function joinModal(ctrl: LobbyController, hs: Hook | Seek): VNode {
  const available = ctrl.canJoin(hs);
  const username = isHook(hs) ? hs.u : hs.username;
  const provisional = isHook(hs) ? hs.prov : hs.provisional;
  const rated = isHook(hs) ? !!hs.ra : hs.mode === 1;

  return modal({
    class: 'lobby-join',
    key: 'join',
    onClose: ctrl.closeJoin,
    content: [
      h('div.opponent', { hook: keyboardHooks(ctrl) }, [
        h(
          'div.who',
          usernameVNodes({
            username: hs.rating ? username : undefined,
            rank: hs.rating && !provisional ? rankFromRating(hs.rating) : undefined,
            countryCode: hs.cc,
          }),
        ),
        hs.rating
          ? h('div.rating', [
              i18n('rating'),
              colonSymbol(),
              `${hs.rating}${provisional ? '?' : ''}`,
            ])
          : null,
      ]),
      h('div.terms', { class: { unavailable: !available } }, [
        h('div.game', { class: { rated }, attrs: dataIcon(getPerfIcon(hs.perf)) }, [
          h('div', [
            h('div.time', { class: { unlimited: !isHook(hs) && !hs.days } }, timeText(hs)),
            h('div', `${i18nPerf(hs.perf)} - ${rated ? i18n('rated') : i18n('casual')}`),
          ]),
        ]),
        renderSide(hs),
      ]),
      h(
        'button.button.button-green',
        {
          class: { disabled: !available },
          attrs: { type: 'button', disabled: !available },
          hook: bind('click', ctrl.confirmJoin),
        },
        available ? i18n('joinTheGame') : i18n('offerNoLongerAvailable'),
      ),
    ],
  });
}

function renderSide(hs: Hook | Seek): VNode {
  const theirColor = isHook(hs) ? hs.c : hs.color;
  const myColor = theirColor && (theirColor === 'sente' ? 'gote' : 'sente');
  const handicap = handicapText(hs);
  // the handicap text already names the side when it is fixed
  const text =
    handicap && myColor
      ? handicap
      : [
          handicap,
          myColor ? i18nFormat('youPlayAsX', colorName(myColor, false)) : i18n('randomColor'),
        ]
          .filter(Boolean)
          .join(' - ');
  return h('div.side', [h(`span.is.color-icon.${myColor || 'random'}`), text]);
}

// kept outside the hooks, which are recreated on every redraw
let release: (() => void) | undefined;

function keyboardHooks(ctrl: LobbyController): Hooks {
  return {
    insert: vnode => {
      const previous = document.activeElement;
      const onKeydown = (e: KeyboardEvent) => {
        if (e.key === 'Escape') ctrl.closeJoin();
        // holding Enter on an offer must not go on to join it
        else if (e.key === 'Enter' && e.repeat) e.preventDefault();
      };
      document.addEventListener('keydown', onKeydown);
      release = () => {
        document.removeEventListener('keydown', onKeydown);
        if (previous instanceof HTMLElement) previous.focus({ preventScroll: true });
      };
      (vnode.elm as HTMLElement).parentElement?.querySelector('button')?.focus();
    },
    destroy: () => release?.(),
  };
}
