import { randomNumber } from 'common/common';
import { modal } from 'common/modal';
import { bind, type MaybeVNode } from 'common/snabbdom';
import { i18n, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { RankedTeam, TeamBattle } from '../../interfaces';
import { playerName } from '../util';

export function joinWithTeamSelector(ctrl: TournamentController): VNode {
  const onClose = () => {
    ctrl.joinWithTeamSelector = false;
    ctrl.redraw();
  };
  const tb = ctrl.data.teamBattle!;
  return modal({
    class: 'tour-modal.team-battle__choice',
    key: 'team-choice',
    content: [
      h('h2.tour-modal__title', i18n('team:pickYourTeam')),
      h(
        'div.team-picker',
        tb.joinWith?.length
          ? [
              h('p', i18n('team:whichTeam')),
              ...tb.joinWith.map(id =>
                h(
                  'button.button',
                  { hook: bind('click', () => ctrl.join(undefined, id), ctrl.redraw) },
                  tb.teams[id],
                ),
              ),
            ]
          : [
              h('p', i18n('team:mustJoinTeam')),
              h(
                'ul',
                shuffleArray(Object.keys(tb.teams)).map(t =>
                  h('li', h('a', { attrs: { href: `/team/${t}` } }, tb.teams[t])),
                ),
              ),
            ],
      ),
    ],
    onClose,
  });
}

export function teamStanding(ctrl: TournamentController): VNode | null {
  const battle = ctrl.data.teamBattle;
  const standing = ctrl.data.teamStanding;
  const bigBattle = battle && Object.keys(battle.teams).length > 10;
  return battle && standing
    ? h('div.standing-table.tour__team-standing', [
        h('table', [
          h(
            'thead',
            h('tr', [
              h('th.rank', '#'),
              h('th.team', i18n('team:teams')),
              h('th.players', i18n('players')),
              h('th.points', { attrs: { title: i18n('points') } }, 'Σ'),
            ]),
          ),
          h('tbody', [
            ...standing.map(rt => teamTr(ctrl, battle, rt)),
            bigBattle ? myTeam(ctrl, battle) : null,
          ]),
        ]),
        bigBattle ? extraTeams(ctrl) : null,
      ])
    : null;
}

function extraTeams(ctrl: TournamentController): VNode {
  return h(
    'a.button.button-empty.view-more',
    { attrs: { href: `/tournament/${ctrl.data.id}/teams` } },
    i18nPluralSame('arena:viewAllXTeams', Object.keys(ctrl.data.teamBattle!.teams).length),
  );
}

function myTeam(ctrl: TournamentController, battle: TeamBattle): MaybeVNode {
  const team = ctrl.data.myTeam;
  return team && team.rank > 10 ? teamTr(ctrl, battle, team) : undefined;
}

export function teamName(battle: TeamBattle, teamId: string): VNode {
  return h(
    battle.hasMoreThanTenTeams ? 'team' : `team.ttc-${Object.keys(battle.teams).indexOf(teamId)}`,
    battle.teams[teamId],
  );
}

function teamTr(ctrl: TournamentController, battle: TeamBattle, team: RankedTeam) {
  const players = [] as (string | VNode)[];
  team.players.forEach((p, i) => {
    if (i > 0) players.push('+');
    players.push(
      h(
        'score.ulpt.user-link',
        {
          key: p.user.name,
          class: { top: i === 0 },
          attrs: {
            'data-href': `/@/${p.user.name}`,
          },
        },
        [
          ...(i === 0
            ? [
                h(
                  'username',
                  playerName({ ...p.user, rating: p.rating, provisional: p.provisional }),
                ),
                ' ',
              ]
            : []),
          `${p.score}`,
        ],
      ),
    );
  });
  return h(
    'tr',
    {
      key: team.id,
      on: {
        click: () => {
          ctrl.showTeamInfo(team.id);
          ctrl.redraw();
        },
      },
    },
    [
      h('td.rank', `${team.rank}`),
      h('td.team', [teamName(battle, team.id)]),
      h(
        'td.players',
        {
          hook: bind('click', e => {
            const href = (e.target as HTMLElement).getAttribute('data-href');
            if (href) {
              ctrl.jumpToPageOf(href.slice(3));
              ctrl.redraw();
            }
          }),
        },
        players,
      ),
      h('td.points', `${team.score}`),
    ],
  );
}

/* Randomize array element order in-place. Using Durstenfeld shuffle algorithm. */
function shuffleArray<A>(array: A[]) {
  for (let i = array.length - 1; i > 0; i--) {
    const j = randomNumber(i + 1);
    [array[i], array[j]] = [array[j], array[i]];
  }
  return array;
}
