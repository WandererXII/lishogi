import { h, type VNode } from 'snabbdom';

// A responsive toolbar can have separate triggers for the same panel.
export function onDropdownDismiss(
  panel: HTMLElement,
  triggers: HTMLElement[],
  close: () => void,
): () => void {
  function outside(e: MouseEvent) {
    const target = e.target as Node;
    if (!panel.contains(target) && !triggers.some(trigger => trigger.contains(target))) close();
  }

  function onKeyDown(e: KeyboardEvent) {
    if (e.key === 'Escape') {
      e.stopPropagation();
      close();
      triggers.find(trigger => trigger.getClientRects().length)?.focus();
    }
  }

  document.addEventListener('click', outside, true);
  document.addEventListener('keydown', onKeyDown, true);
  return () => {
    document.removeEventListener('click', outside, true);
    document.removeEventListener('keydown', onKeyDown, true);
  };
}

export function bindDropdownMenu(
  trigger: HTMLElement,
  panel: HTMLElement,
  { closeOnSelect, onToggle }: { closeOnSelect?: boolean; onToggle?: (open: boolean) => void } = {},
): () => void {
  let unbind: (() => void) | undefined;

  function hide() {
    panel.classList.add('none');
    trigger.setAttribute('aria-expanded', 'false');
    unbind?.();
  }

  function close() {
    hide();
    onToggle?.(false);
  }

  function toggle() {
    if (!panel.classList.contains('none')) return close();
    panel.classList.remove('none');
    trigger.setAttribute('aria-expanded', 'true');
    unbind = onDropdownDismiss(panel, [trigger], close);
    onToggle?.(true);
  }

  hide();
  if (closeOnSelect) panel.addEventListener('click', close);
  trigger.addEventListener('click', toggle);
  return () => {
    hide();
    panel.removeEventListener('click', close);
    trigger.removeEventListener('click', toggle);
  };
}

// Keep a menu per controller so redraws preserve focus and new controllers get fresh handlers.
export function createDropdownMenu(
  redraw: Redraw,
  { closeOnSelect }: { closeOnSelect?: boolean } = {},
) {
  const key = Symbol();
  let open = false;
  let unbind: () => void;

  return (name: string, title: string, icon: string, content: () => VNode[]): VNode[] => [
    h('button.dropdown-menu-open', {
      attrs: { type: 'button', 'data-icon': icon, title, 'aria-label': title },
    }),
    h(
      `div.dropdown-menu.none.${name}`,
      {
        key,
        hook: {
          insert(vnode) {
            const panel = vnode.elm as HTMLElement;
            unbind = bindDropdownMenu(panel.previousElementSibling as HTMLElement, panel, {
              closeOnSelect,
              onToggle(value) {
                open = value;
                redraw();
              },
            });
          },
          destroy() {
            open = false;
            unbind();
          },
        },
      },
      open ? content() : [],
    ),
  ];
}
