import type { VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { ArrangementPlayer } from '../../interfaces';
import { podium } from '../podium';
import { arrangementHasUser } from '../util';

export function arrangementPodium(ctrl: TournamentController): VNode {
  const best = (ctrl.data.standing.players as ArrangementPlayer[])
    .filter(p => !p.kicked)
    .sort((a, b) => b.magicScore - a.magicScore)
    .slice(0, 3);
  const games = ctrl.data.standing.arrangements.filter(a => !!a.gameId);
  return podium(
    best.map(p => {
      const mine = games.filter(a => arrangementHasUser(a, p.id));
      return {
        player: p,
        points: p.score || 0,
        games: mine.length,
        wins: mine.filter(g => g.winner === p.id).length,
      };
    }),
  );
}
