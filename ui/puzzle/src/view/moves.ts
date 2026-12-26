import { icons } from 'common/icons';
import { i18n } from 'i18n';
import { localGlyphMenu } from 'shogi/glyphs';
import {
  analysisLink,
  copyUrlAction,
  type MoveMenu,
  menuAction,
} from 'shogi/move-list/context-menu';
import { renderMoveList } from 'shogi/move-list/view';
import type { VNode } from 'snabbdom';
import type { Controller } from '../interfaces';

export function renderMoves(ctrl: Controller): VNode {
  const vm = ctrl.vm;
  const { root } = ctrl.getTree();
  const showComputer = ctrl.showComputer();
  return renderMoveList({
    root,
    path: vm.path,
    offset: plyOffset(root),
    currentPath: vm.initialPath,
    score: node => (showComputer ? node.ceval : undefined),
    moveClasses: (node, _, isMainline) => ({
      locked: node.puzzle === 'fail' && vm.mode !== 'view',
      hist: isMainline && node.ply < vm.initialNode.ply,
      ...(node.puzzle ? { [node.puzzle]: true } : {}),
    }),
    moveTitle,
    scroll: vm,
    jump: ctrl.userJump,
    menu: path => moveMenu(ctrl, path),
    redraw: ctrl.redraw,
  });
}

// same as `plyOffset` in game/game
function plyOffset(root: Tree.Node): number {
  const startedAtStep = Number.parseInt(root.sfen.split(' ')[3]) || 1;
  return root.ply - (startedAtStep - 1);
}

function moveMenu(ctrl: Controller, path: Tree.Path): MoveMenu {
  const tree = ctrl.getTree();
  const nodes = tree.getNodeList(path);
  const solved = ctrl.vm.mode === 'view';
  const node = nodes[nodes.length - 1];
  return {
    node,
    offset: plyOffset(tree.root),
    items: [
      localGlyphMenu(node, true, glyphs => ctrl.setLocalGlyphs(glyphs, path)),
      copyUrlAction(`/training/${ctrl.getData().puzzle.id}`),
      solved ? analysisLink('standard', nodes, ctrl.vm.pov) : null,
      solved && !tree.pathIsMainline(path)
        ? menuAction(icons.trashBin, i18n('deleteFromHere'), () => ctrl.deleteNode(path))
        : null,
    ],
  };
}

function moveTitle(node: Tree.Node): string | undefined {
  switch (node.puzzle) {
    case 'good':
    case 'win':
      return i18n('bestMove');
    case 'fail':
      return i18n('mistake');
    default:
      return;
  }
}
