import type { MaybeVNodes } from 'common/snabbdom';
import { type Hooks, h } from 'snabbdom';

export function tds(bits: MaybeVNodes): MaybeVNodes {
  return bits.map(bit => h('td', [bit]));
}

export const isActivateKey = (e: KeyboardEvent): boolean => e.key === 'Enter' || e.key === ' ';

// pointer event plus Enter/Space for keyboard users; the element needs a tabindex to get focus
export function bindActivate(
  eventName: 'mousedown' | 'click',
  f: (target: HTMLElement) => void,
  redraw: () => void,
): Hooks {
  return {
    insert: vnode => {
      const el = vnode.elm as HTMLElement;
      el.addEventListener(eventName, e => {
        if (e.button !== 0) return;
        f(e.target as HTMLElement);
        redraw();
      });
      el.addEventListener('keydown', e => {
        const target = e.target as HTMLElement;
        if (!isActivateKey(e) || target.closest('input, select, textarea, a, button')) return;
        e.preventDefault();
        f(target);
        redraw();
      });
    },
  };
}
