import { onDropdownDismiss } from 'common/dropdown-menu';
import { icons } from 'common/icons';
import { bind, type MaybeVNode } from 'common/snabbdom';
import { i18n } from 'i18n';
import { colorName } from 'shogi/color-name';
import { impasseModal } from 'shogi/impasse-modal';
import { h } from 'snabbdom';
import type { Controller } from '../interfaces';

export function renderMenu(ctrl: Controller): MaybeVNode {
  const { menu } = ctrl;
  if (!menu.open) return;
  const close = () => {
    menu.open = false;
    ctrl.redraw();
  };
  return h(
    'div.dropdown-menu.dropdown-menu--up.puzzle__menu',
    {
      hook: {
        insert(vnode) {
          const panel = vnode.elm as HTMLElement;
          const triggers = Array.from(
            panel.parentElement!.querySelectorAll<HTMLElement>('[data-act="menu"]'),
          );
          menu.unbind = onDropdownDismiss(panel, triggers, close);
        },
        destroy: () => menu.unbind?.(),
      },
    },
    h(
      'button',
      {
        attrs: { type: 'button', 'data-icon': icons.book },
        hook: bind('click', () => {
          menu.impasse = true;
          close();
        }),
      },
      i18n('impasse'),
    ),
  );
}

export function renderImpasse(ctrl: Controller): MaybeVNode {
  if (!ctrl.menu.impasse) return;
  return impasseModal({
    rules: 'standard',
    sfen: ctrl.vm.node.sfen,
    initialSfen: ctrl.getData().game.sfen,
    names: { sente: colorName('sente', false), gote: colorName('gote', false) },
    onClose() {
      ctrl.menu.impasse = false;
      ctrl.redraw();
    },
  });
}
