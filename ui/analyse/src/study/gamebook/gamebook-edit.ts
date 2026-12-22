import { loadCssPath } from 'common/assets';
import { requestIdleCallbackWithFallback } from 'common/common';
import { icons } from 'common/icons';
import { bind, type MaybeVNodes } from 'common/snabbdom';
import throttle from 'common/throttle';
import { i18n } from 'i18n';
import { type Hooks, h, type VNode } from 'snabbdom';
import * as control from '../../control';
import type AnalyseCtrl from '../../ctrl';
import { iconTag } from '../../util';

export function running(ctrl: AnalyseCtrl): boolean {
  return (
    !!ctrl.study &&
    ctrl.study.data.chapter.gamebook &&
    !ctrl.gamebookPlay() &&
    ctrl.study.vm.gamebookOverride !== 'analyse'
  );
}

export function render(ctrl: AnalyseCtrl): VNode {
  const study = ctrl.study!;
  const isMyMove = ctrl.turnColor() === ctrl.data.orientation;
  const isCommented = !!(ctrl.node.comments || []).find(c => c.text.length > 2);
  const hasVariation = ctrl.tree.parentNode(ctrl.path).children.length > 1;

  let content: MaybeVNodes;

  const commentHook: Hooks = bind(
    'click',
    () => {
      study.commentForm.start(study.data.chapter.id, ctrl.path, ctrl.node);
      study.vm.toolTab('comments');
      requestIdleCallbackWithFallback(() => document.getElementById('comment-text')?.focus());
    },
    ctrl.redraw,
  );

  if (!ctrl.path) {
    if (isMyMove)
      content = [
        h(
          'div.legend.todo.clickable',
          {
            hook: commentHook,
            class: { done: isCommented },
          },
          [iconTag(icons.talk), h('p', i18n('study:initHelp'))],
        ),
        renderHint(ctrl),
      ];
    else
      content = [
        h(
          'div.legend.clickable',
          {
            hook: commentHook,
          },
          [iconTag(icons.talk), h('p', i18n('study:introGamebook'))],
        ),
        h('div.legend.todo', { class: { done: !!ctrl.node.children[0] } }, [
          iconTag(icons.play),
          h('p', i18n('study:putFirstMove')),
        ]),
      ];
  } else if (ctrl.onMainline) {
    if (isMyMove)
      content = [
        h(
          'div.legend.todo.clickable',
          {
            hook: commentHook,
            class: { done: isCommented },
          },
          [iconTag(icons.talk), h('p', i18n('study:explainMove'))],
        ),
        renderHint(ctrl),
      ];
    else
      content = [
        h(
          'div.legend.clickable',
          {
            hook: commentHook,
          },
          [iconTag(icons.talk), h('p', i18n('study:reflectOnMove'))],
        ),
        hasVariation
          ? null
          : h(
              'div.legend.clickable',
              {
                hook: bind('click', () => control.prev(ctrl), ctrl.redraw),
              },
              [iconTag(icons.play), h('p', i18n('study:variationMoves'))],
            ),
        renderDeviation(ctrl),
      ];
  } else
    content = [
      h(
        'div.legend.todo.clickable',
        {
          hook: commentHook,
          class: { done: isCommented },
        },
        [iconTag(icons.talk), h('p', i18n('study:explainWrongMove'))],
      ),
      h('div.legend', [h('p', i18n('study:orPromote'))]),
    ];

  return h(
    'div.gamebook-edit',
    {
      hook: {
        insert: _ => loadCssPath('analyse.gamebook.edit'),
      },
    },
    content,
  );
}

function renderDeviation(ctrl: AnalyseCtrl): VNode {
  const field = 'deviation';
  return h('div.deviation', [
    h('div.legend.todo', { class: { done: nodeGamebookValue(ctrl.node, field).length > 2 } }, [
      iconTag(icons.talk),
      h('p', i18n('study:otherMove')),
    ]),
    h('textarea', {
      attrs: { placeholder: i18n('study:explainAllWrong') },
      hook: textareaHook(ctrl, field),
    }),
  ]);
}

function renderHint(ctrl: AnalyseCtrl): VNode {
  const field = 'hint';
  return h('div.hint', [
    h('div.legend', [iconTag(icons.infoCircle), h('p', i18n('study:hintOnDemand'))]),
    h('textarea', {
      attrs: {
        placeholder: i18n('study:playerTip'),
      },
      hook: textareaHook(ctrl, field),
    }),
  ]);
}

// one throttle per edited move, so a delayed save isn't replaced by an edit of another move
const savers: Record<string, (gamebook: Tree.Gamebook) => void> = {};

function saveNode(ctrl: AnalyseCtrl, gamebook: Tree.Gamebook): void {
  const study = ctrl.study!;
  if (!study.isWriting()) {
    ctrl.redraw();
    return;
  }
  const path = ctrl.path;
  const ch = study.data.chapter.id;
  const key = `${ch} ${path}`;
  savers[key] ??= throttle(500, (gamebook: Tree.Gamebook) => {
    ctrl.socket.send('setGamebook', { path, ch, gamebook });
    ctrl.redraw();
  });
  savers[key]({ ...gamebook });
}

function nodeGamebookValue(node: Tree.Node, field: 'deviation' | 'hint'): string {
  return node.gamebook?.[field] || '';
}

function textareaHook(ctrl: AnalyseCtrl, field: 'deviation' | 'hint'): Hooks {
  const value = nodeGamebookValue(ctrl.node, field);
  return {
    insert(vnode: VNode) {
      const el = vnode.elm as HTMLInputElement;
      el.value = value;
      el.oninput = () => {
        const node = ctrl.node;
        node.gamebook = node.gamebook || {};
        node.gamebook[field] = el.value.trim();
        saveNode(ctrl, node.gamebook);
      };
      vnode.data!.path = ctrl.path;
      vnode.data!.value = value;
    },
    postpatch(old: VNode, vnode: VNode) {
      const el = vnode.elm as HTMLInputElement;
      // also show edits made by other members, unless there's newer text being typed
      if (
        old.data!.path !== ctrl.path ||
        (old.data!.value !== value && old.data!.value === el.value.trim())
      )
        el.value = value;
      vnode.data!.path = ctrl.path;
      vnode.data!.value = value;
    },
  };
}
