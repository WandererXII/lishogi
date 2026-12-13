import { h, type VNode } from 'snabbdom';

export function userLink(u: string): VNode {
  const trunc = u.substring(0, 14);
  return h(
    'a',
    {
      // can't be inlined because of thunks
      class: {
        'user-link': true,
        ulpt: true,
      },
      attrs: {
        href: `/@/${u}`,
      },
    },
    [trunc],
  );
}
