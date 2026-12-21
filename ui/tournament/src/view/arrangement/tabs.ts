import type { MaybeVNodes } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import { isIn } from '../../tournament';
import { joinWithdraw } from '../button';
import { arrangements } from './arrangements';
import { challenges } from './challenges';
import { players } from './players';

export type Tab = 'games' | 'players' | 'challenges';

// a stored selection may point to the challenges tab while it is unavailable here
function shownTab(ctrl: TournamentController): string | undefined {
  const t = ctrl.activeTab?.();
  return t === 'challenges' && (!isIn(ctrl) || ctrl.data.isFinished) ? 'games' : t;
}

function tab(
  ctrl: TournamentController,
  tab: Tab,
  content: MaybeVNodes,
  kls: Record<string, boolean> = {},
): VNode {
  const select = () => {
    ctrl.activeTab?.(tab);
    ctrl.redraw();
  };
  return h(
    'span',
    {
      class: {
        active: tab === shownTab(ctrl),
        ...kls,
      },
      attrs: { role: 'button', tabindex: kls.hidden || kls.disabled ? -1 : 0 },
      on: {
        mousedown: select,
        keydown: (e: KeyboardEvent) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            select();
          }
        },
      },
    },
    content,
  );
}

function tabs(ctrl: TournamentController, usedTabs: Tab[], asControls = false): VNode {
  const challengesLength = ctrl.challengeData.in.length + ctrl.challengeData.out.length;
  return h(
    'div.tabs-horiz',
    {
      class: {
        tour__controls: asControls,
      },
    },
    [
      ...usedTabs.map(t => {
        if (t === 'players') return tab(ctrl, 'players', [i18n('players')]);
        if (t === 'games') return tab(ctrl, 'games', [i18n('games')]);
        return tab(
          ctrl,
          'challenges',
          [i18n('challenges'), challengesLength > 0 ? ` (${challengesLength})` : undefined],
          {
            hidden: !isIn(ctrl) && !ctrl.data.isFinished && asControls,
            disabled: !isIn(ctrl) || !!ctrl.data.isFinished,
          },
        );
      }),
      (!isIn(ctrl) || !ctrl.data.isStarted) && asControls
        ? h('div.right', joinWithdraw(ctrl))
        : undefined,
    ],
  );
}

export function tabulatedView(
  ctrl: TournamentController,
  usedTabs: Tab[],
  asControls = false,
): VNode {
  return h('div.tabs-wrap', [
    tabs(ctrl, usedTabs, asControls),
    shownTab(ctrl) === 'players'
      ? players(ctrl)
      : shownTab(ctrl) === 'challenges'
        ? challenges(ctrl)
        : arrangements(ctrl),
  ]);
}
