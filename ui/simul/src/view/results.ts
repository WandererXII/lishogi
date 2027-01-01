import * as status from 'game/status';
import { i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import type { Pairing } from '../interfaces';

export default function (ctrl: SimulCtrl): VNode {
  const count = (f: (p: Pairing) => boolean) => ctrl.data.pairings.filter(f).length;
  const playing = count(p => p.game.status < status.ids.aborted);
  const wins = count(p => p.game.winner === p.hostColor);
  const draws = count(p => p.game.status >= status.ids.mate && !p.game.winner);
  const losses = count(p => !!p.game.winner && p.game.winner !== p.hostColor);

  return h('div.simul__bar.results', [
    ctrl.data.isRunning
      ? cell('playing', playing, i18nPluralSame('nbPlaying', playing))
      : undefined,
    cell('win', wins, i18nPluralSame('nbWins', wins)),
    cell('draw', draws, i18nPluralSame('nbDraws', draws)),
    cell('loss', losses, i18nPluralSame('nbLosses', losses)),
  ]);
}

const cell = (cls: string, nb: number, text: string): VNode =>
  h(`div.${cls}`, { key: cls, class: { some: nb > 0 } }, splitNumber(text));

const NumberFirstRegex = /^(\d+)\s(.+)$/;
const NumberLastRegex = /^(.+)\s(\d+)$/;

const splitNumber = (s: string) => {
  const foundFirst = s.match(NumberFirstRegex);
  if (foundFirst) return [h('div.number', foundFirst[1]), h('div.text', foundFirst[2])];
  const foundLast = s.match(NumberLastRegex);
  if (foundLast) return [h('div.number', foundLast[2]), h('div.text', foundLast[1])];
  return h('div.text', s);
};
