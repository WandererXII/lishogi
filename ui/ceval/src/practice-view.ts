import { bind, type MaybeVNode, type MaybeVNodes } from 'common/snabbdom';
import { i18n, i18nFormatCapitalized, i18nVdom } from 'i18n';
import { colorName } from 'shogi/color-name';
import { makeNotation } from 'shogi/notation';
import type { Outcome } from 'shogiops/types';
import { h, type VNode } from 'snabbdom';
import type { Comment, PracticeCtrl } from './practice';

const minDepth = 8;

function renderProgress(ctrl: PracticeCtrl): VNode {
  const depth = ctrl.currentNode().ceval?.depth ?? 0;
  const percent = (100 * Math.max(0, depth - minDepth)) / (ctrl.playableDepth - minDepth);
  return h('div.practice__progress', h('div', { attrs: { style: `width: ${percent}%` } }));
}

function renderEnd(ctrl: PracticeCtrl, end: Outcome): MaybeVNodes {
  return end.winner
    ? [
        h('strong', i18n('checkmate')),
        h(
          'span',
          i18nFormatCapitalized('xWinsGame', colorName(end.winner, ctrl.opts.isHandicap())),
        ),
      ]
    : [h('strong', i18n('theGameIsADraw'))];
}

function renderHint(ctrl: PracticeCtrl): VNode {
  const hint = ctrl.hinting();
  return h(
    'button.practice__action',
    { key: 'hint', attrs: { type: 'button' }, hook: bind('click', ctrl.hint, ctrl.opts.redraw) },
    hint ? (hint.mode === 'piece' ? i18n('seeBestMove') : i18n('hideBestMove')) : i18n('getAHint'),
  );
}

function renderStatus(ctrl: PracticeCtrl, end: Outcome | undefined): MaybeVNodes {
  if (!ctrl.running())
    return [
      h('strong', i18n('youBrowsedAway')),
      h(
        'button.practice__action',
        {
          key: 'resume',
          attrs: { type: 'button' },
          hook: bind('click', ctrl.resume, ctrl.opts.redraw),
        },
        i18n('resumePractice'),
      ),
    ];
  if (end) return renderEnd(ctrl, end);
  if (ctrl.isMyTurn()) return [h('strong', i18n('yourTurn')), renderHint(ctrl)];
  return [h('strong', i18n('computerThinking')), renderProgress(ctrl)];
}

function renderBest(ctrl: PracticeCtrl, { best, prev, prevPath, verdict }: Comment): MaybeVNodes {
  if (!best) return [];
  const move = h(
    'button.practice__best',
    {
      key: prevPath + best,
      attrs: { type: 'button' },
      hook: {
        insert: vnode => {
          const el = vnode.elm as HTMLElement;
          el.addEventListener('click', ctrl.playCommentBest);
          el.addEventListener('mouseover', () => ctrl.commentShape(true));
          el.addEventListener('mouseout', () => ctrl.commentShape(false));
        },
      },
    },
    makeNotation(prev.sfen, ctrl.opts.getVariant(), best, prev.usi),
  );
  return [
    h('span', verdict === 'goodMove' ? i18nVdom('anotherWasX', move) : i18nVdom('bestWasX', move)),
  ];
}

function renderComment(ctrl: PracticeCtrl, end: Outcome | undefined): MaybeVNode {
  if (!ctrl.running()) return;
  const comment = ctrl.comment();
  if (comment)
    return h(`div.practice__comment.${comment.verdict}`, [
      h('strong.practice__verdict', i18n(comment.verdict)),
      ...renderBest(ctrl, comment),
    ]);
  // keeps the row in place between two verdicts
  if (!end && !ctrl.isMyTurn() && ctrl.currentNode().usi)
    return h('div.practice__comment', h('span.practice__wait', i18n('evaluatingYourMove')));
  return;
}

export function renderPractice(ctrl: PracticeCtrl): VNode {
  const end = ctrl.end();
  return h('div.practice', [
    h('div.practice__status', renderStatus(ctrl, end)),
    renderComment(ctrl, end),
  ]);
}
