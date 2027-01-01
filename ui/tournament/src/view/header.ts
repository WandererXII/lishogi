import { startCountdown } from 'common/clock';
import { icons } from 'common/icons';
import { numberFormat } from 'common/number';
import { type MaybeVNode, onInsert } from 'common/snabbdom';
import { i18n, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../ctrl';
import type { ArrangementPlayer, TournamentDataFull } from '../interfaces';
import { joinWithdraw } from './button';
import { arrangementFinished } from './util';

const oneDayInSeconds = 60 * 60 * 24;

function hasFreq(freq: string, d: TournamentDataFull) {
  return d.schedule && d.schedule.freq === freq;
}

// keyed by the schedule so an edited start or duration gets a fresh countdown
function countdown(selector: string, seconds: number, key: string): VNode {
  return h(selector, { key, hook: onInsert(el => startCountdown(el, seconds)) });
}

function clock(ctrl: TournamentController): MaybeVNode {
  const d = ctrl.data;
  if (d.isFinished) return;
  if (d.secondsToFinish && !d.secondsToStart) {
    if (d.secondsToFinish > oneDayInSeconds && ctrl.dateToFinish)
      return h('div.clock.clock-title', [
        h('span.shy', `${i18n('ending')} `),
        h(
          'span',
          ctrl.dateToFinish.toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }),
        ),
      ]);
    else
      return h('div.clock.clock-title', [
        h('span.shy', `${i18n('ending')} `),
        countdown('div.time', d.secondsToFinish, `${d.startsAt}/${d.minutes}`),
      ]);
  }
  if (d.secondsToStart) {
    if (d.secondsToStart > oneDayInSeconds)
      return h('div.clock.clock-title', [
        h('span.shy', `${i18n('starting')} `),
        h('time.timeago', {
          key: d.startsAt,
          attrs: {
            title: new Date(d.startsAt).toLocaleString(),
            datetime: Date.now() + d.secondsToStart * 1000,
          },
          hook: {
            insert(vnode) {
              (vnode.elm as HTMLElement).setAttribute(
                'datetime',
                `${Date.now() + d.secondsToStart! * 1000}`,
              );
            },
          },
        }),
      ]);
    else
      return h('div.clock.clock-title', [
        h('span.shy', `${i18n('starting')} `),
        countdown('div.time', d.secondsToStart, d.startsAt),
      ]);
  } else return;
}

function title(ctrl: TournamentController) {
  const d = ctrl.data;
  if (hasFreq('shield', d))
    return h('h1', [
      h(
        'a.shield-trophy',
        {
          attrs: { href: '/tournament/shields', title: d.fullName },
        },
        d.perf.icon,
      ),
      d.fullName,
    ]);
  return h(
    'h1',
    { attrs: { title: d.fullName } },
    (d.animal
      ? [
          h(
            'a',
            {
              attrs: {
                href: d.animal.url,
                target: '_blank',
              },
            },
            d.animal.name,
          ),
        ]
      : [d.fullName]
    ).concat(
      d.private
        ? [' ', h('span', { attrs: { 'data-icon': icons.lock, title: i18n('isPrivate') } })]
        : [],
    ),
  );
}

function gamesPlayed(ctrl: TournamentController): string | undefined {
  if (ctrl.isArena()) {
    // paired as it goes, so there is no total
    const nb = ctrl.data.nbGames;
    return nb === undefined ? undefined : `${i18n('gamesPlayed')}: ${numberFormat(nb)}`;
  }
  const { players, arrangements } = ctrl.data.standing;
  const active = (players as ArrangementPlayer[]).filter(p => !p.kicked).length;
  const finished = arrangements.filter(arrangementFinished).length;
  // in a round-robin each pair meets once, and games against players kicked since still count
  const total = ctrl.isRobin()
    ? Math.max(finished, (active * (active - 1)) / 2)
    : arrangements.length;
  return total ? `${i18n('gamesPlayed')}: ${finished} / ${total}` : undefined;
}

function status(ctrl: TournamentController): VNode {
  const d = ctrl.data;
  const games = gamesPlayed(ctrl);
  return h('div.tour__main__header__status', [
    d.isFinished
      ? h('span', i18n('finished'))
      : d.isStarted
        ? h('span.playing', i18n('playingRightNow'))
        : null,
    h('span', i18nPluralSame('nbPlayers', d.nbPlayers)),
    games ? h('span', games) : null,
    clock(ctrl),
  ]);
}

// status line below the title and the join button on the right, instead of separate controls
export default function (ctrl: TournamentController): VNode {
  return h('div.tour__main__header', [
    h('div.tour__main__header__title', [title(ctrl), status(ctrl)]),
    h('div.tour__main__header__action', joinWithdraw(ctrl)),
  ]);
}
