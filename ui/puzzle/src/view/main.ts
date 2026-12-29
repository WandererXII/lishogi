import { renderPractice } from 'ceval/practice-view';
import * as cevalView from 'ceval/view';
import { boardControls } from 'common/board-controls';
import { icons } from 'common/icons';
import { bindNonPassive } from 'common/snabbdom';
import stepwiseScroll from 'common/wheel';
import { i18n } from 'i18n';
import { render as renderKeyboardMove } from 'keyboard-move';
import { h, type VNode } from 'snabbdom';
import * as control from '../control';
import type { Controller } from '../interfaces';
import feedbackView from './feedback';
import { renderImpasse, renderMenu } from './menu';
import { renderMoves } from './moves';
import * as shogiground from './shogiground';
import * as side from './side';
import theme from './theme';

function renderAnalyse(ctrl: Controller): VNode {
  return h('div.puzzle__moves.areplay', [renderMoves(ctrl)]);
}

// to prevent accidental double clicks
let loading: Timeout | undefined;

function controls(ctrl: Controller): VNode {
  const node = ctrl.vm.node;
  const practice = ctrl.practice();
  const nextNode = node.children[0];
  const goNext =
    ctrl.vm.mode == 'play' && nextNode && nextNode.puzzle != 'fail' && ctrl.vm.canViewSolution;
  const canViewSolution = () => ctrl.vm.canViewSolution || ctrl.curator;

  function setLoading(): void {
    clearTimeout(loading);
    loading = setTimeout(() => {
      loading = undefined;
      ctrl.redraw();
    }, 500);
  }

  const menu = {
    act: 'menu',
    title: i18n('menu'),
    icon: icons.menu,
    expanded: ctrl.menu.open,
    cls: { active: ctrl.menu.open },
  };

  return h('div.puzzle__controls', [
    boardControls({
      col1: [
        ...(loading
          ? [
              {
                act: 'noop',
                icon: icons.ellipsis,
                cls: { disabled: true },
              },
            ]
          : ctrl.vm.mode !== 'view'
            ? [
                {
                  act: 'solution',
                  text: i18n('viewTheSolution'),
                  cls: { disabled: !canViewSolution() },
                },
              ]
            : !ctrl.getData().user || ctrl.getData().casual
              ? []
              : [
                  {
                    act: 'vote-up',
                    icon: icons.thumbsUp,
                    cls: { 'vote-up': true },
                  },
                  {
                    act: 'vote-down',
                    icon: icons.thumbsUp,
                    cls: { 'vote-down': true },
                  },
                ]),
        menu,
      ],
      col2: {
        left: {
          title: i18n('practiceWithComputer'),
          act: 'practice',
          icon: icons.bullseye,
          cls: {
            active: !!practice,
            disabled: !ctrl.canPractice(),
          },
        },
        right: menu,
      },
      onClick(act) {
        if (act === 'solution' && canViewSolution()) {
          setLoading();
          ctrl.viewSolution();
        } else if (act === 'vote-up') {
          setLoading();
          ctrl.vote(true);
        } else if (act === 'vote-down') {
          setLoading();
          ctrl.vote(false);
        } else if (act === 'practice') ctrl.togglePractice();
        else if (act === 'menu') {
          ctrl.menu.open = !ctrl.menu.open;
          ctrl.redraw();
        }
      },
      jumps: {
        first: {
          click: () => {
            control.first(ctrl);
          },
          disabled: !node.ply,
        },
        prev: {
          click: () => {
            control.prev(ctrl);
          },
          disabled: !node.ply,
        },
        next: {
          click: () => {
            control.next(ctrl);
          },
          disabled: !nextNode,
          glowing: goNext,
        },
        last: {
          click: () => {
            control.last(ctrl);
          },
          disabled: !nextNode,
          glowing: goNext,
        },
        redraw: ctrl.redraw,
      },
    }),
    renderMenu(ctrl),
  ]);
}

let cevalShown = false;

export default function (ctrl: Controller): VNode {
  const showCeval = ctrl.vm.showComputer();
  const gaugeOn = ctrl.showEvalGauge();
  const practice = ctrl.practice();
  if (cevalShown !== showCeval) {
    if (!cevalShown) ctrl.vm.autoScrollRequested = true;
    cevalShown = showCeval;
  }
  return h(
    `main.puzzle.puzzle-${ctrl.getData().replay ? 'replay' : 'play'}`,
    {
      class: { 'gauge-on': gaugeOn },
    },
    [
      h('aside.puzzle__side', [
        side.replay(ctrl),
        side.puzzleBox(ctrl),
        side.userBox(ctrl),
        side.config(ctrl),
        theme(ctrl),
        ctrl.curator
          ? h(
              'a',
              { attrs: { href: `/training/report/puzzle/${ctrl.getData().puzzle.id}` } },
              'View reports',
            )
          : undefined,
      ]),
      h(
        'div.puzzle__board.main-board',
        {
          hook:
            'ontouchstart' in window || window.lishogi.storage.get('scrollMoves') == '0'
              ? undefined
              : bindNonPassive(
                  'wheel',
                  stepwiseScroll((e: WheelEvent, scroll: boolean) => {
                    const target = e.target as HTMLElement;
                    if (target.tagName !== 'SG-PIECES') return;
                    e.preventDefault();
                    if (e.deltaY > 0 && scroll) control.next(ctrl);
                    else if (e.deltaY < 0 && scroll) control.prev(ctrl);
                    ctrl.redraw();
                  }),
                ),
        },
        shogiground.renderBoard(ctrl),
      ),
      cevalView.renderGauge(ctrl.getCeval()),
      h('div.puzzle__tools', [
        // we need the wrapping div here
        // so the siblings are only updated when ceval is added
        h(
          `div.ceval-wrap.${ctrl.vm.lastFeedback}`,
          {
            class: { active: showCeval },
          },
          showCeval
            ? [
                cevalView.renderCeval(ctrl.getCeval()),
                practice ? renderPractice(practice) : cevalView.renderPvs(ctrl.getCeval()),
              ]
            : h('div.ceval'),
        ),
        renderAnalyse(ctrl),
        feedbackView(ctrl),
      ]),
      controls(ctrl),
      session(ctrl),
      renderImpasse(ctrl),
      ctrl.keyboardMove ? renderKeyboardMove(ctrl.keyboardMove) : null,
    ],
  );
}

function session(ctrl: Controller) {
  const rounds = ctrl.session.get().rounds;
  const current = ctrl.getData().puzzle.id;
  if (!rounds.length) return h('div.puzzle__session');
  return h('div.puzzle__session', [
    ...rounds.map(round => {
      const rd = round.ratingDiff
        ? round.ratingDiff > 0
          ? `+${round.ratingDiff}`
          : round.ratingDiff
        : null;
      return h(
        `a.result-${round.result}${rd ? '' : '.result-empty'}`,
        {
          key: round.id,
          class: {
            current: current == round.id,
          },
          attrs: {
            href: `/training/${ctrl.session.theme}/${round.id}`,
          },
        },
        rd,
      );
    }),
    rounds.find(r => r.id == current)
      ? h('a.session-new', {
          key: 'new',
          attrs: {
            href: `/training/${ctrl.session.theme}`,
          },
        })
      : h('a.result-cursor.current', {
          key: current,
          attrs: {
            // the page's own route serves this puzzle again with the same rated status
            // (session, replay, daily, direct); anonymous theme routes pick a random one
            href: ctrl.getData().user
              ? location.pathname
              : `/training/${ctrl.session.theme}/${current}`,
          },
        }),
  ]);
}
