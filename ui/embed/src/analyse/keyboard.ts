import type { AnalyseCtrl } from './ctrl';

// same keys as the viewer the embed used before (Mousetrap in ui/analyse/src/keyboard.ts)
export function bindKeyboard(ctrl: AnalyseCtrl): void {
  document.addEventListener('keydown', e => {
    if (e.ctrlKey || e.altKey || e.metaKey || isEditable(e.target)) return;
    const key = e.key.length === 1 ? e.key.toLowerCase() : e.key;
    const action = e.shiftKey ? shiftKeys[key] : keys[key];
    if (!action) return;
    e.preventDefault();
    action(ctrl);
    ctrl.redraw();
  });
}

type Action = (ctrl: AnalyseCtrl) => void;

const keys: Record<string, Action> = {
  ArrowLeft: c => c.prev(),
  j: c => c.prev(),
  ArrowRight: c => c.next(),
  k: c => c.next(),
  ArrowUp: c => c.first(),
  '0': c => c.first(),
  Home: c => c.first(),
  ArrowDown: c => c.last(),
  End: c => c.last(),
  $: c => c.last(),
};

const shiftKeys: Record<string, Action> = {
  ArrowLeft: c => c.exitVariation(),
  j: c => c.exitVariation(),
  ArrowRight: c => c.enterVariation(),
  k: c => c.enterVariation(),
  $: c => c.last(),
};

function isEditable(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null;
  return !!el && (['INPUT', 'SELECT', 'TEXTAREA'].includes(el.tagName) || el.isContentEditable);
}
