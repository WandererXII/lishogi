import { icons } from 'common/icons';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../../ctrl';
import type { Arrangement, ArrangementPlayer } from '../../../interfaces';
import {
  arrangementFinished,
  arrangementHasUser,
  arrangementPoints,
  moreButton,
  rankCell,
  player as renderPlayer,
} from '../../util';

const maxlength = 20;

let expanded = false;

export function organizedStanding(ctrl: TournamentController): VNode {
  const players = ctrl.data.standing.players as ArrangementPlayer[];
  if (!players.length)
    return h('div.standing-table.org-standing', h('div.empty-tab', i18n('noPlayersJoinedYet')));

  const trim = players.length > maxlength && !expanded;
  const maxScore = Math.max(0, ...players.filter(p => !p.kicked).map(p => p.score || 0));
  const games = ctrl.data.standing.arrangements
    .filter(a => !!a.startedAt)
    .sort((a, b) => a.startedAt! - b.startedAt!);

  return h('div.standing-table.org-standing', { class: { trimmed: trim } }, [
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
      h(
        'tbody',
        (trim ? players.slice(0, maxlength) : players).map((p, i) =>
          playerRow(ctrl, p, i + 1, maxScore, games),
        ),
      ),
    ]),
    trim
      ? moreButton(() => {
          expanded = true;
          ctrl.redraw();
        })
      : null,
  ]);
}

function playerRow(
  ctrl: TournamentController,
  player: ArrangementPlayer,
  rank: number,
  maxScore: number,
  games: Arrangement[],
): VNode {
  return h(
    'tr',
    {
      key: player.id,
      class: { me: ctrl.opts.userId === player.id, kicked: !!player.kicked },
      on: {
        click: () => {
          ctrl.showPlayerInfo(player);
          ctrl.redraw();
        },
      },
    },
    [
      rankCell(player, rank),
      h('td.player', renderPlayer(player, { asLink: false })),
      h(
        'td.sheet',
        games.filter(a => arrangementHasUser(a, player.id)).map(a => result(ctrl, a, player.id)),
      ),
      h(
        'td.points',
        { class: { winner: !player.kicked && !!maxScore && maxScore === player.score } },
        player.kicked ? '-' : player.score || 0,
      ),
    ],
  );
}

function result(ctrl: TournamentController, a: Arrangement, userId: string): VNode {
  return arrangementFinished(a)
    ? arrangementPoints(ctrl, a, userId)
    : h('i.playing', { attrs: { 'data-icon': icons.play, title: i18n('playingRightNow') } });
}
