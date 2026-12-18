import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type LearnCtrl from '../../ctrl';
import { focusBoard } from '../../ground';
import { stages } from '../../svg';
import { keyboardClick, trapFocus } from '../../util';

export default function (ctrl: LearnCtrl): VNode {
  const vm = ctrl.vm!;
  const start = (e: Event) => {
    e.stopPropagation();
    if (ctrl.vm) ctrl.vm.stageState = 'running';
    ctrl.redraw();
    focusBoard(ctrl);
  };
  return h(
    'div.learn__screen-overlay.starting',
    {
      attrs: { role: 'dialog', 'aria-modal': 'true' },
      on: {
        keydown: trapFocus,
        click: start,
      },
    },
    h('div.learn__screen.', [
      h('h1', `${i18nFormat('learn:stageX', vm.stage.id)}: ${vm.stage.title}`),
      h(`div.stage-img.${vm.stage.key}.categ-${vm.category.key}`, {
        props: {
          innerHTML: stages[vm.stage.key],
        },
      }),
      h('p', vm.stage.intro),
      h(
        'div.buttons',
        h(
          'a.next',
          {
            ...keyboardClick(start),
            hook: { insert: vnode => (vnode.elm as HTMLElement).focus() },
          },
          i18n('learn:letsGo'),
        ),
      ),
    ]),
  );
}
