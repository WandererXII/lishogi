import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
import { i18n } from 'i18n';
import { allGlyphs } from 'shogi/glyphs';
import { type MoveMenu, menuAction } from 'shogi/move-list/context-menu';
import { glyphClasses } from 'shogi/move-list/move';
import { h, type VNode } from 'snabbdom';
import { type TreeWrapper, path as treePath } from 'tree';
import type AnalyseCtrl from './ctrl';
import type { StudyCtrl } from './study/interfaces';
import * as studyView from './study/study-view';

export function moveMenu(ctrl: AnalyseCtrl, path: Tree.Path): MoveMenu {
  const node = ctrl.tree.nodeAtPath(path);
  const onMainline = ctrl.tree.pathIsMainline(path) && !ctrl.tree.pathIsForcedVariation(path);
  const gameLength = ctrl.study?.data.chapter.gameLength;
  const gamePath = gameLength
    ? treePath.fromNodeList(ctrl.mainline.slice(0, gameLength + 1))
    : treePath.root;
  const isGameMove = !!gameLength && treePath.contains(gamePath, path);
  const leavesGame = !treePath.contains(path, gamePath);
  return {
    node,
    offset: ctrl.plyOffset(),
    items: [
      ctrl.study?.vm.mode.write ? renderGlyphs(ctrl.study, path, node) : null,
      onMainline || !isNestedInsideNested(ctrl.tree, path)
        ? null
        : menuAction(icons.up, i18n('promoteVariation'), () => ctrl.promote(path, false)),
      onMainline || leavesGame
        ? null
        : menuAction(icons.right, i18n('makeMainLine'), () => ctrl.promote(path, true)),
      isGameMove
        ? null
        : menuAction(icons.trashBin, i18n('deleteFromHere'), () => ctrl.deleteNode(path)),
      ...(ctrl.study ? studyView.contextMenu(ctrl.study, path, node) : []),
      onMainline && !isGameMove
        ? menuAction(icons.exit, i18n('forceVariation'), () => ctrl.forceVariation(path, true))
        : null,
    ],
  };
}

function renderGlyphs(study: StudyCtrl, path: Tree.Path, node: Tree.Node): VNode {
  return h(
    'div.glyphs',
    allGlyphs.map(glyph =>
      h('a', {
        class: { ...glyphClasses([glyph]), active: !!node.glyphs?.some(g => g.id === glyph.id) },
        attrs: { 'data-symbol': glyph.symbol, type: 'button', title: glyph.name },
        hook: bind('click', () => {
          study.makeChange('toggleGlyph', { id: glyph.id, ch: study.data.chapter.id, path });
        }),
      }),
    ),
  );
}

function isNestedInsideNested(tree: TreeWrapper, path: Tree.Path): boolean {
  let depth = 0;
  const nodes = tree.getNodeList(path);
  for (let i = 1; i < nodes.length; i++) {
    const parent = nodes[i - 1];
    if (parent.children[0]?.id !== nodes[i].id) depth++;

    if (depth >= 2) return true;
  }
  return false;
}
