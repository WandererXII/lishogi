import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type LearnCtrl from '../ctrl';
import { focusBoard } from '../ground';
import { samuraiHelmet, stages } from '../svg';
import { backToMenu, keyboardClick } from '../util';

export default function (ctrl: LearnCtrl): VNode {
  return h('div.learn__side-map', [
    h('div.stages', [
      h(
        'a.back',
        {
          attrs: { href: '/learn' },
          on: {
            click: e => {
              e.preventDefault();
              backToMenu(ctrl);
            },
          },
        },
        [h('div.stage-img', { props: { innerHTML: samuraiHelmet } }), i18n('learn:menu')],
      ),
      ...ctrl.categories.map(categ => {
        return h(
          'div.categ',
          {
            class: { active: categ.key === ctrl.vm?.sideCategory },
          },
          [
            h(
              'h2',
              keyboardClick(() => {
                if (ctrl.vm) {
                  ctrl.vm.sideCategory = categ.key;
                  ctrl.redraw();
                }
              }),
              categ.name,
            ),
            h(
              'div.categ_stages',
              categ.stages.map(s => {
                const result =
                  ctrl.progress.get(s.key).filter(s => s > 0).length === s.levels.length;
                const status = s.key === ctrl.vm?.stage.key ? 'active' : result ? 'done' : 'future';
                return h(
                  `a.stage.${status}`,
                  {
                    attrs: { href: `/learn#/${s.id}` },
                    on: {
                      click: e => {
                        e.preventDefault();
                        ctrl.setLesson(s.id);
                        ctrl.redraw();
                        focusBoard(ctrl);
                      },
                    },
                  },
                  [
                    h('div.stage-img', {
                      props: {
                        innerHTML: stages[s.key],
                      },
                    }),
                    h('span', s.title),
                  ],
                );
              }),
            ),
          ],
        );
      }),
    ]),
  ]);
}
