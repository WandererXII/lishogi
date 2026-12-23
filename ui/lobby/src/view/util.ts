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

// kept outside the hooks, which are recreated on every redraw
let release: (() => void) | undefined;

// Escape closes the modal, and closing gives the focus back to where it was
export function modalKeyboardHooks(d: {
  onClose: () => void;
  onKeydown: (e: KeyboardEvent) => void;
  onInsert: (el: HTMLElement) => void;
}): Hooks {
  return {
    insert: vnode => {
      const previous = document.activeElement;
      const onKeydown = (e: KeyboardEvent) => {
        if (e.key === 'Escape') d.onClose();
        else d.onKeydown(e);
      };
      document.addEventListener('keydown', onKeydown);
      release = () => {
        document.removeEventListener('keydown', onKeydown);
        if (previous instanceof HTMLElement) previous.focus({ preventScroll: true });
      };
      d.onInsert(vnode.elm as HTMLElement);
    },
    destroy: () => release?.(),
  };
}
