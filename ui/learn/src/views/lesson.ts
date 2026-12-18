import { icons } from 'common/icons';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type LearnCtrl from '../ctrl';
import { focusBoard } from '../ground';
import type { Level } from '../interfaces';
import { keyboardClick } from '../util';
import congrats from './congrats';
import completed from './overlays/completed';
import starting from './overlays/starting';
import side from './side';

const star = h('i', { attrs: { 'data-icon': icons.starFull } });

function makeStars(score: number): VNode {
  const stars = [];
  for (let i = 0; i < score; i++) stars.push(star);
  return h(`span.stars.st${stars.length}`, stars);
}

function progress(ctrl: LearnCtrl) {
  const vm = ctrl.vm!;
  return h(
    'div.progress',
    vm.stage.levels.map((level: Level) => {
      const score = ctrl.progress.get(vm.stage.key)[level.id - 1];
      const status = level.id === vm.level.id ? 'active' : score ? 'done' : 'future';
      const label = score ? makeStars(score) : h('span.id', level.id);
      return h(
        `a.${status}`,
        {
          attrs: { href: `/learn#/${vm.stage.id}/${level.id}` },
          on: {
            click: e => {
              e.preventDefault();
              ctrl.setLesson(vm.stage.id, level.id);
              ctrl.redraw();
              focusBoard(ctrl);
            },
          },
        },
        label,
      );
    }),
  );
}

function renderFailed(ctrl: LearnCtrl) {
  return h(
    'div.result.failed',
    {
      on: {
        click: () => {
          ctrl.restartLevel();
        },
      },
    },
    [
      h('h2', i18n('learn:puzzleFailed')),
      h(
        'button',
        {
          on: {
            click: e => {
              e.stopPropagation();
              ctrl.restartLevel();
              focusBoard(ctrl);
            },
          },
        },
        i18n('learn:retry'),
      ),
    ],
  );
}

function renderCompleted(ctrl: LearnCtrl) {
  const vm = ctrl.vm!;
  return h(
    'div.result.completed',
    {
      on: {
        click: () => {
          ctrl.nextLesson();
          ctrl.redraw();
        },
      },
    },
    [
      h('h2', congrats()),
      vm.stageState === 'end'
        ? h(
            'button',
            {
              on: {
                click: e => {
                  // the level is already completed, the panel would advance a second time
                  e.stopPropagation();
                  ctrl.nextLesson();
                  ctrl.redraw();
                  focusBoard(ctrl);
                },
              },
            },
            i18n('next'),
          )
        : makeStars(vm.score || 0),
    ],
  );
}

function renderInfo(ctrl: LearnCtrl, inert: boolean) {
  if (!ctrl.vm?.level.text) return null;
  const data = keyboardClick(e => {
    e.stopPropagation();
    ctrl.completeLevel();
  });
  data.attrs = { ...data.attrs, inert };
  return h('a.info-text', data, ctrl.vm.level.text);
}

function shogigroundBoard(ctrl: LearnCtrl, inert: boolean): VNode {
  return h('div.sg-wrap', {
    attrs: { inert },
    hook: {
      insert: (vnode: VNode) => {
        ctrl.shogiground.attach({ board: vnode.elm as HTMLElement });
      },
      destroy: () => {
        ctrl.shogiground.detach({ board: true });
      },
    },
  });
}

export default function (ctrl: LearnCtrl): VNode {
  const vm = ctrl.vm!;
  const stage = vm.stage;
  const level = vm.level;
  const stageStarting = vm.stageState === 'init';
  const stageEnding = vm.stageState === 'completed';

  const covered = stageStarting || stageEnding;
  return h('div.main.learn learn--run', [
    h('div.learn__side', side(ctrl)),
    h('div.learn__main.main-board', [
      stageStarting ? starting(ctrl) : null,
      stageEnding ? completed(ctrl) : null,
      shogigroundBoard(ctrl, covered),
      renderInfo(ctrl, covered),
    ]),
    h('div.learn__table', [
      h('div.wrap', [
        h('div.title', [h('h2', stage.title), h('p.subtitle', stage.subtitle)]),
        vm.levelState === 'fail'
          ? renderFailed(ctrl)
          : vm.levelState === 'completed'
            ? renderCompleted(ctrl)
            : h('div.goal', level.goal),
        progress(ctrl),
      ]),
    ]),
  ]);
}
