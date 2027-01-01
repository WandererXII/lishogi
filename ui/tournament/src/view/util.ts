import { icons } from 'common/icons';
import { destroy, initOneWithState, update } from 'common/mini-board';
import { numberFormat } from 'common/number';
import { bind, dataIcon, type MaybeVNode, type MaybeVNodes, proverb } from 'common/snabbdom';
import { ids } from 'game/status';
import { i18n } from 'i18n';
import { rankFromRating } from 'shogi/rank';
import { usernameVNodes } from 'shogi/username';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../ctrl';
import type { Arrangement, BasePlayer, Featured } from '../interfaces';

export function miniBoard(game: Featured): VNode {
  return h(
    `a.mini-board.v-${game.variant}.mini-board-${game.id}`,
    {
      key: game.id,
      sfen: game.sfen,
      attrs: {
        href: `/${game.id}${game.color === 'sente' ? '' : '/gote'}`,
      },
      hook: {
        insert(vnode) {
          initOneWithState(vnode.elm as HTMLElement, {
            variant: game.variant,
            sfen: game.sfen,
            orientation: game.color,
            lastMove: game.lastMove,
            live: game.id,
          });
        },
        postpatch(old, vnode) {
          if (old.data?.sfen !== game.sfen)
            update(vnode.elm as HTMLElement, game.sfen, game.lastMove);
        },
        destroy: vnode => destroy(vnode.elm as HTMLElement),
      },
    },
    h('div.sg-wrap'),
  );
}

export function ratio2percent(r: number): string {
  return `${Math.round(100 * r)}%`;
}

// rank, name and flag, the same in all formats. Like elsewhere, provisional ratings have no rank
export function playerName(
  p:
    | { name: string; title?: string; rating?: number; provisional?: boolean; countryCode?: string }
    | undefined,
): MaybeVNodes {
  return usernameVNodes({
    username: p?.name || '?',
    title: p?.title,
    rank: p?.rating && !p.provisional ? rankFromRating(p.rating) : undefined,
    countryCode: p?.countryCode,
  });
}

export function player(
  p: BasePlayer,
  config: {
    asLink?: boolean;
    defender?: boolean;
    leader?: boolean;
    status?: { online: boolean };
  },
): VNode {
  return h(
    `a.ulpt.user-link${p.name.length > 15 ? '.long' : ''}${config.status?.online ? '.online' : ''}`,
    {
      attrs: config.asLink
        ? {
            'data-user-title': p.title || '',
            href: `/@/${p.name}`,
          }
        : { 'data-href': `/@/${p.name}`, 'data-user-title': p.title || '' },
    },
    [
      config.status ? h(`i.line${p.patron ? '.patron' : ''}`) : null,
      h(
        `span.name.tour__name${config.defender ? '.defender.text' : config.leader ? '.leader.text' : ''}`,
        config.leader ? { attrs: dataIcon(icons.crown) } : {},
        playerName(p),
      ),
    ],
  );
}

// kicked and paused players have an icon instead of their number
export function rankCell(p: { withdraw?: boolean; kicked?: boolean }, rank: number): VNode {
  return h(
    'td.rank',
    p.withdraw
      ? h('i', {
          attrs: {
            'data-icon': p.kicked ? icons.cancel : icons.pause,
            title: p.kicked ? i18n('denied') : i18n('pause'),
          },
        })
      : rank,
  );
}

export function numberRow(name: string, value: any, typ?: string): VNode {
  return h('tr', [
    h('th', name),
    h(
      'td',
      typ === 'raw'
        ? value
        : typ === 'percent'
          ? value[1] > 0
            ? ratio2percent(value[0] / value[1])
            : 0
          : numberFormat(value),
    ),
  ]);
}

export function arrangementHasUser(a: Arrangement, userId: string): boolean {
  return a.user1?.id === userId || a.user2?.id === userId;
}

export function arrangementFinished(a: Arrangement): boolean {
  return !!a.status && a.status >= ids.mate;
}

// points of the player in a finished game
export function arrangementPoints(
  ctrl: TournamentController,
  a: Arrangement,
  userId: string | undefined,
): VNode {
  const points = a.points || ctrl.defaultArrangementPoints;
  if (!a.winner) return h('span.draw', points.d);
  return a.winner === userId ? h('span.win', points.w) : h('span.loss', points.l);
}

export function moreButton(onClick: () => void): VNode {
  return h('button.button.button-empty.view-more', { hook: bind('click', onClick) }, i18n('more'));
}

export const flatpickrConfig: Parameters<(typeof window)['flatpickr']>[1] = {
  dateFormat: 'U',
  altInput: true,
  altFormat: 'Z',
  enableTime: true,
  time_24hr: true,
  formatDate: (date, format) => {
    if (format === 'U') return Math.floor(date.getTime()).toString();
    return date.toLocaleString();
  },
  parseDate: (dateString, format) => {
    if (format === 'U') {
      return new Date(Number.parseInt(dateString));
    }
    return new Date(dateString);
  },
  disableMobile: true,
  locale: document.documentElement.lang as any,
};

// rounded up, the picker only selects whole minutes
export function arrangementMinDate(ctrl: TournamentController): Date {
  const min = Math.max(new Date(ctrl.data.startsAt).getTime(), Date.now());
  return new Date(Math.ceil(min / 60000) * 60000);
}

export function proverbWrap(ctrl: TournamentController): MaybeVNode {
  return ctrl.data.proverb ? proverb(ctrl.data.proverb) : null;
}
