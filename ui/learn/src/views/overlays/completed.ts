import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { nextStage } from '../../categories';
import type LearnCtrl from '../../ctrl';
import { focusBoard } from '../../ground';
import { average, backToMenu, trapFocus } from '../../util';

function makeStars(score: number): VNode[] {
  const stars = [];
  for (let i = 0; i < score; i++) stars.push(h('div.star-wrap', h('i.star')));
  return stars;
}

export default function (ctrl: LearnCtrl): VNode {
  const stage = ctrl.vm!.stage;
  const next = nextStage(stage.id);
  const stars = Math.floor(average(ctrl.progress.get(stage.key)));
  return h(
    'div.learn__screen-overlay.completed',
    {
      attrs: { role: 'dialog', 'aria-modal': 'true' },
      on: {
        keydown: trapFocus,
        click: () => {
          // the Next button's click bubbles here after it opened the next stage
          if (ctrl.vm?.stageState === 'completed') ctrl.vm.stageState = 'end';
          ctrl.redraw();
        },
      },
      // the overlay covers the board, move keyboard focus onto its actions
      hook: {
        insert: vnode => (vnode.elm as HTMLElement).querySelector('button')?.focus(),
      },
    },
    h('div.learn__screen', [
      h('div.stars', makeStars(stars)),
      h('h1', i18nFormat('learn:stageXComplete', stage.id)),
      h('p', stage.complete),
      h('div.buttons', [
        next
          ? h(
              'button.button',
              {
                on: {
                  click: () => {
                    ctrl.nextLesson();
                    ctrl.redraw();
                    focusBoard(ctrl);
                  },
                },
              },
              [`${i18n('learn:next')}: `, `${next.title} `],
            )
          : null,
        h(
          'button.button.button-red',
          {
            on: {
              click: () => backToMenu(ctrl),
            },
          },
          i18n('learn:backToMenu'),
        ),
      ]),
    ]),
  );
}
