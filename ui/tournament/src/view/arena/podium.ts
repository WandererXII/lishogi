import { i18n } from 'i18n';
import type { VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { Podium } from '../../interfaces';
import { podium } from '../podium';
import { ratio2percent } from '../util';

function extra(p: Podium): [string, string | number][] {
  const rows: [string, string | number][] = [];
  if (p.performance) rows.push([i18n('performance'), p.performance]);
  if (p.nb.game) rows.push([i18n('berserkRate'), ratio2percent(p.nb.berserk / p.nb.game)]);
  return rows;
}

export function arenaPodium(ctrl: TournamentController): VNode {
  return podium(
    (ctrl.data.podium || []).map(p => ({
      player: p,
      points: p.score,
      games: p.nb.game,
      wins: p.nb.win,
      extra: extra(p),
    })),
  );
}
