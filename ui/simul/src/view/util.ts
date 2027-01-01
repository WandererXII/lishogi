import { rankFromRating } from 'shogi/rank';
import { usernameVNodes } from 'shogi/username';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import type { SimulUser } from '../interfaces';

export function player(p: SimulUser, ctrl: SimulCtrl): VNode {
  const isHost = ctrl.data.host.id === p.id;
  return h(
    'a.ulpt.user-link',
    {
      class: { online: !!p.online },
      attrs: {
        href: `/@/${p.id}`,
        'data-user-title': p.title || '',
      },
    },
    [
      !isHost ? h(`i.line${p.patron ? '.patron' : ''}`) : undefined,
      ...usernameVNodes({
        username: p.name,
        title: p.title,
        rank: p.rating && !p.provisional ? rankFromRating(p.rating) : undefined,
        countryCode: p.countryCode,
      }),
    ],
  );
}

export const title = (ctrl: SimulCtrl): VNode => {
  return h('div', [
    h('h1', { attrs: { title: ctrl.data.name } }, ctrl.data.name),
    h('span.author', player(ctrl.data.host, ctrl)),
  ]);
};
