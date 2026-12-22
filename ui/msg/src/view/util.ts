import { hookMobileMousedown } from 'common/mobile';
import type { MaybeVNodes } from 'common/snabbdom';
import { usernameVNodes } from 'shogi/username';
import { type Hooks, h, type VNode } from 'snabbdom';
import type { User } from '../interfaces';

export function userIcon(user: User, cls: string): VNode {
  return h(
    `div.user-link.${cls}`,
    {
      class: {
        online: !!user.online,
        offline: !user.online,
      },
      attrs: {
        'data-user-title': user.title || '',
      },
    },
    [h(`i.line${user.patron ? '.patron' : ''}${user.id === 'lishogi' ? '.moderator' : ''}`)],
  );
}

export function userName(user: User): MaybeVNodes {
  return usernameVNodes({
    username: user.name,
    title: user.title,
    countryCode: user.countryCode,
  });
}

// pointer or keyboard activation, for non-button elements with tabindex and role=button
export function hookSelect(f: () => void): Hooks {
  return {
    insert(vnode) {
      hookMobileMousedown(f).insert!(vnode);
      (vnode.elm as HTMLElement).addEventListener('keydown', e => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          f();
        }
      });
    },
  };
}

export const selectAttrs = { tabindex: 0, role: 'button' };
