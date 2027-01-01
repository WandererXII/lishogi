import { flatpickr } from 'common/assets';
import { icons } from 'common/icons';
import { modal } from 'common/modal';
import type { MaybeVNode } from 'common/snabbdom';
import throttle from 'common/throttle';
import { i18n } from 'i18n';
import { colorName } from 'shogi/color-name';
import { opposite } from 'shogiground/util';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { Arrangement, ArrangementUser } from '../../interfaces';
import xhr from '../../xhr';
import {
  arrangementFinished,
  arrangementMinDate,
  arrangementPoints,
  flatpickrConfig,
  playerName,
  player as renderPlayer,
} from '../util';

let fInstance: any = null;
let showCalendar = false;

let interval: number | undefined;
let visibilityListener: (() => void) | undefined;
const onlineCache = new Map<string, boolean>();

export function arrangementModal(ctrl: TournamentController): MaybeVNode {
  const a = ctrl.arrangement;
  if (!a) return;

  const throttleLoadOnlineStatus = throttle(15000, () => loadOnlineStatus(ctrl));
  const maybeLoadOnlineStatus = () => {
    if (document.visibilityState === 'visible') throttleLoadOnlineStatus();
  };

  return modal({
    class: 'tour-modal',
    key: 'arrangement',
    onInsert() {
      stopOnlinePolling();
      visibilityListener = maybeLoadOnlineStatus;
      document.addEventListener('visibilitychange', visibilityListener);
      interval = setInterval(maybeLoadOnlineStatus, 35000);
      loadOnlineStatus(ctrl);
    },
    onClose() {
      stopOnlinePolling();

      showCalendar = false;
      ctrl.showArrangement(undefined);

      ctrl.redraw();
    },
    content: [
      h(
        'div.arr-modal',
        {
          hook: { destroy: stopOnlinePolling },
          on: {
            click: (e: MouseEvent) => {
              // the clicked day may already be replaced, so it's looked up in the path
              const wrap = document.querySelector('.suggested-time-wrap');
              if (showCalendar && wrap && !e.composedPath().includes(wrap)) closeCalendar(ctrl, a);
            },
            keydown: (e: KeyboardEvent) => {
              if (showCalendar && e.key === 'Escape') {
                e.preventDefault(); // keeps the modal open
                closeCalendar(ctrl, a);
              }
            },
          },
        },
        [header(a), users(ctrl, a), details(ctrl, a), suggestedTimes(ctrl, a), actions(ctrl, a)],
      ),
    ],
  });
}

// the modal can also be dismissed without onClose (edit, annul)
function stopOnlinePolling(): void {
  if (visibilityListener) document.removeEventListener('visibilitychange', visibilityListener);
  visibilityListener = undefined;
  clearInterval(interval);
  interval = undefined;
}

function loadOnlineStatus(ctrl: TournamentController): void {
  const userId1 = ctrl.arrangement?.user1?.id;
  const userId2 = ctrl.arrangement?.user2?.id;
  const users = [userId1, userId2].filter(u => u);

  if (users.length)
    window.lishogi.xhr
      .json('GET', '/api/users/status', {
        url: {
          ids: `${users.join(',')}`,
        },
      })
      .then((res: { id: string; online?: boolean }[]) => {
        if (userId1) onlineCache.set(userId1, !!res.find(p => p.id === userId1)?.online);
        if (userId2) onlineCache.set(userId2, !!res.find(p => p.id === userId2)?.online);
        ctrl.redraw();
      })
      .catch(() => {
        if (userId1) onlineCache.delete(userId1);
        if (userId2) onlineCache.delete(userId2);
        ctrl.redraw();
      });
}

function header(a: Arrangement): VNode {
  return h('h2.tour-modal__title', a.name || statusName(a));
}

function statusName(a: Arrangement): string {
  if (!a.status) return i18n('tourArrangements:gameScheduling');
  return arrangementFinished(a) ? i18n('finished') : i18n('playingRightNow');
}

// me on the left
function users(ctrl: TournamentController, a: Arrangement): VNode {
  const [left, right] =
    a.user2 && a.user2.id === ctrl.opts.userId ? [a.user2, a.user1] : [a.user1, a.user2];

  return h('div.arr-users', [
    playerSection(ctrl, a, left),
    h(
      'div.arr-score',
      arrangementFinished(a)
        ? [
            arrangementPoints(ctrl, a, left?.id),
            h('span.vs', '–'),
            arrangementPoints(ctrl, a, right?.id),
          ]
        : h('span.vs', '–'),
    ),
    playerSection(ctrl, a, right),
  ]);
}

function playerSection(
  ctrl: TournamentController,
  a: Arrangement,
  user: ArrangementUser | undefined,
): VNode {
  const player = ctrl.data.standing.players.find(p => p.id === user?.id);

  return h(
    'div.arr-user',
    { class: { winner: !!user && a.winner === user.id } },
    user && player
      ? [
          renderPlayer(player, {
            asLink: true,
            status: {
              online: !!onlineCache.get(player.id),
            },
          }),
          colors(a, user),
        ]
      : h('span.user-link', h('span.name.tour__name', playerName(player))),
  );
}

function somePlayerLeft(ctrl: TournamentController, a: Arrangement): boolean {
  return ctrl.data.standing.players.some(
    p => p.withdraw && (p.id === a.user1?.id || p.id === a.user2?.id),
  );
}

// my game, still to be played
function canArrange(ctrl: TournamentController, a: Arrangement): boolean {
  return ctrl.arrangementHasMe(a) && !ctrl.data.isFinished && !a.gameId && !somePlayerLeft(ctrl, a);
}

function suggestedTimes(ctrl: TournamentController, a: Arrangement): MaybeVNode {
  if (a.locked || !canArrange(ctrl, a)) return;
  const isFirst = a.user1?.id === ctrl.opts.userId;
  const me = isFirst ? a.user1 : a.user2;
  const opponent = isFirst ? a.user2 : a.user1;

  return h('div.arr-times', [
    h('h3', i18n('tourArrangements:suggestedTime')),
    opponent ? opponentTime(ctrl, a, opponent) : null,
    me ? myTimeInput(ctrl, a, me) : null,
  ]);
}

function opponentTime(ctrl: TournamentController, a: Arrangement, user: ArrangementUser): VNode {
  const at = user.scheduledAt;
  const name = ctrl.data.standing.players.find(p => p.id === user.id)?.name;
  return h('div.arr-times__opponent', [
    h('span.name', name || '?'),
    formatDate(at),
    at && at > Date.now() && at !== a.scheduledAt
      ? h(
          'button.button.button-green.button-thin',
          {
            attrs: { title: i18n('tourArrangements:acceptSuggestedTime') },
            on: { click: () => ctrl.arrangementTime(a, new Date(at)) },
          },
          i18n('accept'),
        )
      : null,
  ]);
}

function showStoredTime(user: ArrangementUser): void {
  if (!fInstance) return;
  const date = user.scheduledAt ? new Date(user.scheduledAt) : undefined;
  fInstance.setDate(date, false);
  // passed times can't be selected, but are still shown
  if (date) fInstance.altInput.value = date.toLocaleString();
}

// without saving the picked time
function closeCalendar(ctrl: TournamentController, a: Arrangement): void {
  const me = [a.user1, a.user2].find(u => u?.id === ctrl.opts.userId);
  showCalendar = false;
  if (me) showStoredTime(me);
  fInstance?.altInput.blur();
  ctrl.redraw();
}

function myTimeInput(ctrl: TournamentController, a: Arrangement, user: ArrangementUser): VNode {
  return h(
    'div.suggested-time-wrap',
    {
      class: {
        'hide-calendar': !showCalendar,
      },
    },
    [
      h(
        'div.flatpickr-input-wrap',
        {
          on: {
            click: () => {
              if (!showCalendar) {
                showCalendar = true;
                fInstance?.set('minDate', arrangementMinDate(ctrl));
                showStoredTime(user);
                ctrl.redraw();
                document
                  .querySelector('.suggested-time-wrap')
                  ?.scrollIntoView({ behavior: 'smooth', block: 'start' });
              } else closeCalendar(ctrl, a);
            },
          },
        },
        h('input.flatpickr', {
          key: user.scheduledAt,
          attrs: {
            title: user.scheduledAt
              ? i18n('tourArrangements:suggestDifferentTime')
              : i18n('tourArrangements:suggestedTime'),
            placeholder: i18n('tourArrangements:suggestTime'),
          },
          hook: {
            insert: (node: VNode) => {
              flatpickr().then(() => {
                fInstance = window.flatpickr(node.elm as HTMLInputElement, {
                  ...flatpickrConfig,
                  inline: true,
                  minDate: arrangementMinDate(ctrl),
                  maxDate: ctrl.dateToFinish,
                  onChange: () => {
                    ctrl.redraw();
                  },
                });
                showStoredTime(user);
              });
            },
            destroy: () => {
              if (fInstance) fInstance.destroy();
              fInstance = null;
            },
          },
        }),
      ),
      h('div.calendar-button-wrap', [
        h(
          'button.button.button-green.text',
          {
            attrs: {
              'data-icon': icons.correct,
            },
            on: {
              click: () => {
                const date: Date | undefined = fInstance?.selectedDates[0];
                showCalendar = false;
                // the new time is shown once the server has stored it
                showStoredTime(user);
                ctrl.redraw();
                if (date && date.getTime() !== user.scheduledAt) ctrl.arrangementTime(a, date);
              },
            },
          },
          i18n('confirm'),
        ),
        user.scheduledAt
          ? h('button.button.button-red', {
              attrs: {
                'data-icon': icons.trashBin,
                title: i18n('delete'),
              },
              on: {
                click: () => {
                  showCalendar = false;
                  ctrl.arrangementTime(a, undefined);
                  ctrl.redraw();
                },
              },
            })
          : null,
      ]),
    ],
  );
}

function colors(a: Arrangement, user: ArrangementUser): MaybeVNode {
  if (!a.gameId && a.color) {
    const color = a.user1?.id === user.id ? a.color : opposite(a.color);
    return h(`div.color-icon.${color}`, {
      attrs: {
        title: colorName(color, false),
      },
    });
  } else return;
}

function row(label: string, value: MaybeVNode | string): VNode {
  return h('div', [h('dt', label), h('dd', value)]);
}

function details(ctrl: TournamentController, a: Arrangement): VNode {
  const points = ctrl.isOrganized() ? a.points || ctrl.defaultArrangementPoints : a.points;

  return h('dl.side-meta__info', [
    a.startedAt
      ? row(i18n('tourArrangements:startedAt'), formatDate(a.startedAt))
      : row(i18n('tourArrangements:scheduledAt'), formatDate(a.scheduledAt)),
    points ? row(i18n('tourArrangements:pointsWDL'), `${points.w}/${points.d}/${points.l}`) : null,
    a.prevGameIds?.length
      ? row(
          i18n('tourArrangements:annulledGames'),
          h(
            'div.annulled-games',
            a.prevGameIds.map(gid =>
              h('a', { attrs: { href: `/${gid}`, target: '_blank' } }, `#${gid}`),
            ),
          ),
        )
      : null,
  ]);
}

function actions(ctrl: TournamentController, a: Arrangement): MaybeVNode {
  const canManage = ctrl.isOrganizer() && !ctrl.data.isFinished;
  const buttons = [
    canManage && ctrl.isOrganized() ? editButton(ctrl, a) : null,
    canManage && !ctrl.isOrganized() && a.gameId ? annulButton(ctrl, a) : null,
    a.gameId
      ? h('a.button', { attrs: { href: `/${a.gameId}` } }, i18n('tourArrangements:goToGame'))
      : refuseChallengeButton(ctrl, a),
  ];
  const canChallenge = canArrange(ctrl, a);
  if (!canChallenge && !buttons.some(b => b)) return;

  return h('div.arr-actions', [
    h('div.arr-actions__buttons', [...buttons, canChallenge ? challengeButton(ctrl, a) : null]),
    canChallenge
      ? h(
          'p.help',
          ctrl.myGameId() ? i18n('youArePlaying') : i18n('tourArrangements:gameWillNotStart'),
        )
      : null,
  ]);
}

function editButton(ctrl: TournamentController, a: Arrangement): VNode {
  return h(
    'button.button.button-empty.text',
    {
      attrs: { 'data-icon': icons.gear },
      on: {
        click: () => {
          ctrl.showArrangement(undefined);
          ctrl.showOrganizerArrangement(a);
        },
      },
    },
    i18n('edit'),
  );
}

function annulButton(ctrl: TournamentController, a: Arrangement): VNode {
  return h(
    'button.button.button-empty.button-red',
    {
      on: {
        click: () => {
          if (confirm(`${i18n('tourArrangements:annulResults')} - ${i18n('notReversible')}`))
            ctrl.annulGame(a.id, a.gameId);
        },
      },
    },
    i18n('tourArrangements:annulResults'),
  );
}

// decline a received challenge or cancel a sent one
function refuseChallengeButton(ctrl: TournamentController, a: Arrangement): MaybeVNode {
  const challenge = ctrl.arrangementChallenge(a);
  if (!challenge) return;
  const isIn = ctrl.challengeData.in.includes(challenge);

  return h(
    'button.button.button-empty.button-red',
    {
      on: {
        click: () =>
          window.lishogi.xhr
            .text('POST', `/challenge/${challenge.id}/${isIn ? 'decline' : 'cancel'}`)
            .catch(() =>
              window.lishogi.announce({
                msg: i18n(isIn ? 'failedToDeclineChallenge' : 'failedToCancelChallenge'),
              }),
            ),
      },
    },
    i18n(isIn ? 'decline' : 'cancel'),
  );
}

function challengeButton(ctrl: TournamentController, a: Arrangement): VNode {
  const text = ctrl.arrangementChallenge(a) ? i18n('viewChallenge') : i18n('challengeToPlay');
  const disabled = !ctrl.data.isStarted || !!ctrl.myGameId() || !a.user1 || !a.user2;

  return h(
    'button.button',
    {
      attrs: {
        title: ctrl.data.isStarted
          ? text
          : `${i18n('starting')} ${new Date(ctrl.data.startsAt).toLocaleString()}`,
        disabled,
      },
      class: { disabled },
      on: { click: () => xhr.challenge(ctrl, a) },
    },
    text,
  );
}

function formatDate(dateNumber: number | undefined): VNode {
  if (!dateNumber) return h('span.date', '-');
  const date = new Date(dateNumber);
  return h(
    'span.date',
    { attrs: { title: date.toUTCString() } },
    date.toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }),
  );
}
