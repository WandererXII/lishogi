import { icons } from 'common/icons';
import { dataIcon, type MaybeVNodes } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { ArenaPlayer, PageData } from '../../interfaces';
import { rankCell, player as renderPlayer } from '../util';
import { teamName } from './battle';

const scoreTagNames = ['score', 'streak', 'double'];

function scoreTag(s: any) {
  return h(scoreTagNames[(s[1] || 1) - 1], [Array.isArray(s) ? s[0] : s]);
}

function playerTr(ctrl: TournamentController, player: ArenaPlayer) {
  if (!player.sheet) return;
  const userId = player.name.toLowerCase();
  const nbScores = player.sheet.scores.length;
  const battle = ctrl.data.teamBattle;
  return h(
    'tr',
    {
      key: userId,
      class: {
        me: ctrl.opts.userId === userId,
        kicked: !!player.kicked,
        long: nbScores > 35,
        xlong: nbScores > 80,
      },
      on: {
        click: () => {
          ctrl.showPlayerInfo(player);
          ctrl.redraw();
        },
      },
    },
    [
      rankCell(player, player.rank),
      h('td.player', [
        renderPlayer(player, {
          asLink: false,
          defender: userId === ctrl.data.defender,
        }),
        ...(battle && player.team ? [' ', teamName(battle, player.team)] : []),
      ]),
      h('td.sheet', player.sheet.scores.map(scoreTag)),
      h(
        'td.points',
        { class: { winner: !player.kicked && player.rank === 1 && !!player.sheet.total } },
        [
          player.kicked
            ? h('strong', '-')
            : player.sheet.fire && !ctrl.data.isFinished
              ? h('strong.is-gold', { attrs: dataIcon(icons.streak) }, player.sheet.total)
              : h('strong', player.sheet.total),
        ],
      ),
    ],
  );
}

let lastBody: MaybeVNodes | undefined;

export function arenaStanding(ctrl: TournamentController, pag: PageData): VNode {
  const tableBody = pag.currentPageResults
    ? pag.currentPageResults.map(res => playerTr(ctrl, res as ArenaPlayer))
    : lastBody;
  if (pag.currentPageResults) lastBody = tableBody;
  if (!pag.nbResults)
    return h('div.standing-table.tour__standing', h('div.empty-tab', i18n('noPlayersJoinedYet')));
  return h(
    'div.standing-table.tour__standing',
    {
      class: { loading: !pag.currentPageResults },
    },
    h('table', [
      h(
        'thead',
        h('tr', [
          h('th.rank', '#'),
          h('th.player', i18n('player')),
          h('th.sheet', i18n('games')),
          h('th.points', { attrs: { title: i18n('points') } }, 'Σ'),
        ]),
      ),
      h('tbody', tableBody),
    ]),
  );
}
