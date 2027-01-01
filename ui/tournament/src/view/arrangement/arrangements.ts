import { icons } from 'common/icons';
import type { MaybeVNodes } from 'common/snabbdom';
import { ids } from 'game/status';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { Arrangement, ArrangementUser } from '../../interfaces';
import { isIn } from '../../tournament';
import { arrangementFinished, arrangementPoints, moreButton, playerName } from '../util';

const maxlength = 15;

let expanded = false;
// challenges and games of round-robin and organized tournaments, in a box of their own
export function gamesView(ctrl: TournamentController): VNode {
  const arrangements = ctrl.data.standing.arrangements;
  const challenged =
    isIn(ctrl) && !ctrl.data.isFinished
      ? [...ctrl.challengeData.in, ...ctrl.challengeData.out].flatMap(c => {
          const arr = c.tourInfo?.arrId && ctrl.findOrCreateArrangement(c.tourInfo.arrId);
          return arr ? [arr] : [];
        })
      : [];
  const challengedIds = new Set(challenged.map(a => a.id));

  const unfinished = arrangements.filter(a => !arrangementFinished(a)).sort(compareScheduledAt);
  const mine = unfinished.filter(a => ctrl.arrangementHasMe(a));
  const others = unfinished.filter(
    a => !ctrl.arrangementHasMe(a) && (!!a.scheduledAt || !!a.gameId || ctrl.isOrganized()),
  );
  const mineFirst = [...mine, ...others];

  const playingGroup = { title: i18n('playingRightNow'), arrs: mineFirst.filter(isPlaying) };
  const upcomingGroup = {
    title: i18n('broadcast:upcoming'),
    // challenged ones are already listed on top
    arrs: mineFirst.filter(a => !isPlaying(a) && !challengedIds.has(a.id)),
  };
  const finishedGroup = {
    title: i18n('finished'),
    arrs: arrangements
      .filter(arrangementFinished)
      .sort((a, b) => (b.startedAt || 0) - (a.startedAt || 0)),
  };

  const groups = ctrl.data.isFinished
    ? [finishedGroup, playingGroup, upcomingGroup]
    : [playingGroup, upcomingGroup, finishedGroup];

  const total = groups.reduce((sum, { arrs }) => sum + arrs.length, 0);
  const trimArrs = total > maxlength && !expanded;

  let left = trimArrs ? maxlength : total;
  const renderedGroups = groups.flatMap(({ title, arrs }) => {
    const shown = arrs.slice(0, left);
    left -= shown.length;
    return shown.length ? [h('h3.arr-group', title), renderGames(ctrl, shown)] : [];
  });
  if (challenged.length)
    renderedGroups.unshift(h('h3.arr-group', i18n('challenges')), renderGames(ctrl, challenged));

  const withNewGameButton = ctrl.isOrganized() && ctrl.isOrganizer() && !ctrl.data.isFinished;

  return h('div.tour__games.box', [
    withNewGameButton
      ? h(
          'button.new-game.text',
          {
            attrs: { 'data-icon': icons.createNew },
            on: {
              click: () => ctrl.showOrganizerArrangement(ctrl.newArrangementSettings()),
            },
          },
          i18n('createAGame'),
        )
      : null,
    ...(renderedGroups.length ? renderedGroups : [h('div.empty-tab', i18n('noGameFound'))]),
    trimArrs
      ? moreButton(() => {
          expanded = true;
          ctrl.redraw();
        })
      : null,
  ]);
}

export function renderGames(ctrl: TournamentController, arrs: Arrangement[]): VNode {
  const players = ctrl.data.standing.players;
  const renderedArrs = arrs.map(a => {
    const arrPlayers = [
      players.find(p => p.id === a.user1?.id),
      players.find(p => p.id === a.user2?.id),
    ];
    const at = a.startedAt || a.scheduledAt;
    const date = at ? new Date(at) : undefined;

    return h(
      'tr',
      {
        key: a.id,
        // challenges waiting for my answer
        class: { me: ctrl.challengeData.in.some(c => c.tourInfo?.arrId === a.id) },
        attrs: {
          'data-key': a.id,
        },
      },
      [
        h('td.game-name', { attrs: { title: a.name || '' } }, a.name),
        h(
          'td.p1',
          { class: { winner: isWinner(a, a.user1) } },
          h('span.tour__name', playerName(arrPlayers[0])),
        ),
        h('td.score', score(ctrl, a)),
        h(
          'td.p2',
          { class: { winner: isWinner(a, a.user2) } },
          h('span.tour__name', playerName(arrPlayers[1])),
        ),
        h('td.right.time', { class: { overdue: isOverdue(a) } }, [
          // small screens have no column for it
          a.name ? h('div.name-above', a.name) : null,
          date
            ? h(
                'time.timeago',
                { key: date.getTime(), attrs: { datetime: date.getTime() } },
                window.lishogi.timeago.format(date),
              )
            : null,
        ]),
      ],
    );
  });

  return h(
    'table.slist.arr-list',
    h(
      'tbody',
      {
        on: {
          click: arrangementRowClick(ctrl),
        },
      },
      renderedArrs,
    ),
  );
}

function arrangementRowClick(ctrl: TournamentController): (e: Event) => void {
  return e => {
    const target = (e.target as HTMLElement).closest('tr');
    const key = target?.dataset.key;
    const arr = key ? ctrl.findOrCreateArrangement(key) : undefined;

    if (arr) ctrl.showArrangement(arr);
  };
}

// games without a date last, in their stored order
function compareScheduledAt(a: Arrangement, b: Arrangement): number {
  if (!a.scheduledAt || !b.scheduledAt) return Number(!a.scheduledAt) - Number(!b.scheduledAt);
  // games that should have been played already go after the ones still to come
  return Number(isOverdue(a)) - Number(isOverdue(b)) || a.scheduledAt - b.scheduledAt;
}

function isPlaying(a: Arrangement): boolean {
  return a.status === ids.started;
}

function isOverdue(a: Arrangement): boolean {
  return !a.status && !!a.scheduledAt && a.scheduledAt < Date.now();
}

function isWinner(a: Arrangement, user: ArrangementUser | undefined): boolean {
  return !!a.winner && a.winner === user?.id;
}

function score(ctrl: TournamentController, a: Arrangement): MaybeVNodes {
  if (!arrangementFinished(a)) {
    const icon = (icon: string, title: string) =>
      h('i', { attrs: { 'data-icon': icon, title }, class: { playing: isPlaying(a) } });
    if (isPlaying(a)) return [icon(icons.play, i18n('playingRightNow'))];
    if (ctrl.arrangementChallenge(a)) return [icon(icons.challenge, i18n('challenges'))];
    if (a.scheduledAt) return [icon(icons.clock, i18n('tourArrangements:scheduled'))];
    return [h('span.vs', '–')];
  }
  return [
    arrangementPoints(ctrl, a, a.user1?.id),
    h('span.vs', '–'),
    arrangementPoints(ctrl, a, a.user2?.id),
  ];
}
