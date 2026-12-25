import type { MaybeVNode } from 'common/snabbdom';
import { finished } from 'game/status';
import { renderResult } from 'game/view/result';
import { analysisLink } from 'shogi/move-list/context-menu';
import { renderMoveList } from 'shogi/move-list/view';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import type { AnalyseCtrl } from '../ctrl';

export function renderMoves(ctrl: AnalyseCtrl): VNode {
  const game = ctrl.data.game;
  const offset = (game.startedAtPly ?? 0) - ((game.startedAtStep ?? 1) - 1);
  return h(
    'div.analyse__tools',
    h('div.analyse__moves.areplay', [
      renderMoveList({
        root: ctrl.tree.root,
        path: ctrl.path,
        offset,
        showGlyphs: true,
        comments: { variant: game.variant.key },
        score: node => node.eval,
        scroll: ctrl,
        jump: ctrl.jump,
        menu: path => {
          const nodes = ctrl.tree.getNodeList(path);
          return {
            node: nodes[nodes.length - 1],
            offset,
            items: [analysisLink(game.variant.key, nodes, ctrl.data.orientation)],
          };
        },
        redraw: ctrl.redraw,
      }),
      renderGameResult(ctrl),
    ]),
  );
}

function renderGameResult(ctrl: AnalyseCtrl): MaybeVNode {
  const { game } = ctrl.data;
  const variant = game.variant.key;
  const handicap = isHandicap({ rules: variant, sfen: game.initialSfen });
  const endStatus = ctrl.study?.chapter.setup.endStatus;
  if (finished(ctrl.data as any))
    return renderResult({
      variant,
      status: game.status,
      winner: game.winner,
      isHandicap: handicap,
    });
  else if (endStatus)
    return renderResult({
      variant,
      status: endStatus.status,
      winner: endStatus.winner,
      isHandicap: handicap,
    });
  return null;
}
