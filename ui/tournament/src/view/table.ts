import { icons } from 'common/icons';
import { bindNonPassive } from 'common/snabbdom';
import { i18n } from 'i18n';
import { opposite } from 'shogiground/util';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../ctrl';
import type {
  Duel,
  DuelPlayer,
  DuelTeams,
  Featured,
  FeaturedPlayer,
  TeamBattle,
} from '../interfaces';
import { teamName } from './arena/battle';
import { miniBoard, playerName, player as renderPlayer } from './util';

function featuredPlayer(player: FeaturedPlayer) {
  return h('div.tour__featured__player', [
    h('span.rank', `#${player.rank}`),
    renderPlayer(player, {
      asLink: true,
    }),
    player.berserk
      ? h('i', {
          attrs: {
            'data-icon': icons.berserk,
            title: i18n('arena:berserked'),
          },
        })
      : null,
  ]);
}

function featured(f: Featured): VNode {
  return h('div.tour__featured', [
    featuredPlayer(f[opposite(f.color)]),
    miniBoard(f),
    featuredPlayer(f[f.color]),
  ]);
}

function duelPlayer(p: DuelPlayer, battle?: TeamBattle, duelTeams?: DuelTeams): VNode {
  const team = duelTeams?.[p.n.toLowerCase()];
  return h('div.tour__duels__player', [
    h('span.rank', `#${p.k}`),
    h(
      'span.name.tour__name',
      // the rating is 0 while provisional
      playerName({ name: p.n, title: p.t, rating: p.r, countryCode: p.cc }),
    ),
    battle && team ? teamName(battle, team) : null,
  ]);
}

function renderDuel(battle?: TeamBattle, duelTeams?: DuelTeams) {
  return (d: Duel) =>
    h(
      'a.glpt',
      {
        key: d.id,
        attrs: { href: `/${d.id}` },
      },
      d.p.map(p => duelPlayer(p, battle, duelTeams)),
    );
}

export default function (ctrl: TournamentController): VNode {
  return h('div.tour__table', [
    ctrl.data.featured ? featured(ctrl.data.featured) : null,
    ctrl.data.duels.length
      ? h(
          'section.tour__duels',
          {
            hook: bindNonPassive('click', _ => !ctrl.disableClicks),
          },
          [h('h2', i18n('topGames'))].concat(
            ctrl.data.duels.map(renderDuel(ctrl.data.teamBattle, ctrl.data.duelTeams)),
          ),
        )
      : null,
  ]);
}
