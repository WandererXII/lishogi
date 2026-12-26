import { compactDuration } from 'common/clock';
import { playable } from 'game/game';
import { i18n } from 'i18n';
import { renderMoveList } from 'shogi/move-list/view';
import type { Classes, VNode } from 'snabbdom';
import { path as treePath } from 'tree';
import { renderTime } from './clocks';
import { moveMenu } from './context-menu';
import type AnalyseCtrl from './ctrl';
import type { ConcealOf } from './interfaces';
import { bestEval, showGlyphs } from './move-view';

export function renderMoves(ctrl: AnalyseCtrl, concealOf?: ConcealOf): VNode {
  const showComputer = ctrl.showComputer();
  const currentPath = findCurrentPath(ctrl);
  return renderMoveList({
    root: ctrl.tree.root,
    path: ctrl.path,
    currentPath,
    offset: ctrl.plyOffset(),
    showGlyphs: showGlyphs(ctrl),
    comments: ctrl.showComments
      ? {
          variant: ctrl.data.game.variant.key,
          hidden: c => c.by === 'lishogi' && (!showComputer || !!ctrl.retro),
        }
      : undefined,
    score: node => (showComputer ? bestEval(node) : undefined),
    movetime: (node, path) => {
      const centis = ctrl.getMovetime(node);
      if (centis !== undefined) return renderTime(centis, false);
      const seconds = ctrl.getCorresMovetime(node, path);
      return seconds === undefined ? undefined : compactDuration(seconds);
    },
    conceal: concealOf?.(true),
    moveClasses: (_, path, isMainline) => moveClasses(ctrl, currentPath, path, isMainline),
    lineReplacement: (node, parentPath) =>
      node.comp && ctrl.retro?.hideComputerLine(node, parentPath)
        ? i18n('learnFromThisMistake')
        : undefined,
    scroll: ctrl,
    jump: ctrl.userJump,
    redraw: ctrl.redraw,
    menu: path => moveMenu(ctrl, path),
  });
}

function moveClasses(
  ctrl: AnalyseCtrl,
  currentPath: Tree.Path | undefined,
  path: Tree.Path,
  isMainline: boolean,
): Classes {
  const gameLength = ctrl.study?.data.chapter.gameLength;
  const afterGame =
    !currentPath &&
    !!ctrl.gamePath &&
    path !== ctrl.gamePath &&
    treePath.contains(path, ctrl.gamePath);
  return {
    nongame: afterGame || (isMainline && !!gameLength && gameLength < treePath.size(path)),
  };
}

function findCurrentPath(ctrl: AnalyseCtrl): Tree.Path | undefined {
  return (
    (!ctrl.synthetic && playable(ctrl.data) && ctrl.initialPath) || ctrl.retro?.current()?.prev.path
  );
}
