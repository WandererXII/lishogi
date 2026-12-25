import * as cevalView from 'ceval/view';
import type { MaybeVNodes } from 'common/snabbdom';
import { renderIndex, renderMove, type Score } from 'shogi/move-list/move';

interface Opts {
  showEval?: boolean;
  showGlyphs?: boolean;
  offset?: number;
}

export function bestEval(node: Tree.Node): Score | undefined {
  return cevalView.getBestEval({ client: node.ceval, server: node.eval });
}

export function renderIndexAndMove(node: Tree.Node, opts: Opts): MaybeVNodes | undefined {
  if (!node.usi) return; // initial position
  return [
    renderIndex(node.ply, opts.offset, true),
    ...renderMove(node, {
      score: opts.showEval ? bestEval(node) : undefined,
      showGlyphs: opts.showGlyphs,
    }),
  ];
}
