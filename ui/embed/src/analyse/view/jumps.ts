import { icons } from 'common/icons';
import { onInsert } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { AnalyseCtrl } from '../ctrl';

export function renderJumps(ctrl: AnalyseCtrl): VNode {
  const canJumpPrev = ctrl.path !== '';
  const canJumpNext = !!ctrl.node.children[0];
  return h(
    'div.analyse__controls',
    h(
      'div.jumps',
      {
        hook: onInsert(el => {
          el.addEventListener('click', e => {
            const action = dataAct(e);
            if (action === 'prev') ctrl.prev();
            else if (action === 'next') ctrl.next();
            else return;
            ctrl.redraw();
          });
        }),
      },
      [jumpButton(icons.prev, 'prev', canJumpPrev), jumpButton(icons.next, 'next', canJumpNext)],
    ),
  );
}

function jumpButton(icon: string, effect: 'prev' | 'next', enabled: boolean): VNode {
  const label = effect === 'prev' ? i18n('prev') : i18n('next');
  return h('button.fbt', {
    class: { disabled: !enabled },
    attrs: {
      'data-act': effect,
      'data-icon': icon,
      title: label,
      'aria-label': label,
      'aria-disabled': String(!enabled),
    },
  });
}

function dataAct(e: Event): string | null {
  const target = e.target as HTMLElement;
  return (
    target.getAttribute('data-act') || (target.parentNode as HTMLElement).getAttribute('data-act')
  );
}
