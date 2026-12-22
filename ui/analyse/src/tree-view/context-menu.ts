import { icons } from 'common/icons';
import { bind, onInsert } from 'common/snabbdom';
import { i18n } from 'i18n';
import { baseGlyphs } from 'shogi/glyphs';
import { h, type VNode } from 'snabbdom';
import { type TreeWrapper, path as treePath } from 'tree';
import type AnalyseCtrl from '../ctrl';
import patch from '../patch';
import * as studyView from '../study/study-view';
import { nodeFullName } from '../util';

interface Opts {
  path: Tree.Path;
  root: AnalyseCtrl;
}

interface Coords {
  x: number;
  y: number;
}

interface PageOrClientPos {
  pageX?: number;
  pageY?: number;
  clientX?: number;
  clientY?: number;
}

const elementId = 'analyse-cm';

function getPosition(e: MouseEvent | TouchEvent): Coords | null {
  let pos = e as PageOrClientPos;
  if ('touches' in e && e.touches.length > 0) pos = e.touches[0];
  if (pos.pageX || pos.pageY)
    return {
      x: pos.pageX!,
      y: pos.pageY!,
    };
  else if (pos.clientX || pos.clientY)
    return {
      x: pos.clientX! + document.body.scrollLeft + document.documentElement!.scrollLeft,
      y: pos.clientY! + document.body.scrollTop + document.documentElement!.scrollTop,
    };
  else return null;
}

function positionMenu(menu: HTMLElement, coords: Coords): void {
  const menuWidth = menu.offsetWidth + 4;
  const menuHeight = menu.offsetHeight + 4;
  // page coordinates
  const minX = window.scrollX;
  const minY = window.scrollY;
  const maxX = minX + window.innerWidth - menuWidth;
  const maxY = minY + window.innerHeight - menuHeight;

  menu.style.left = `${Math.max(minX, Math.min(coords.x, maxX))}px`;
  menu.style.top = `${Math.max(minY, Math.min(coords.y, maxY))}px`;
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

function action(icon: string, text: string, handler: () => void): VNode {
  return h(
    'a',
    {
      attrs: { 'data-icon': icon },
      hook: bind('click', handler),
    },
    text,
  );
}

function view(opts: Opts, coords: Coords): VNode {
  const ctrl = opts.root;
  const node = ctrl.tree.nodeAtPath(opts.path);
  const onMainline =
    ctrl.tree.pathIsMainline(opts.path) && !ctrl.tree.pathIsForcedVariation(opts.path);
  const gameLength = ctrl.study?.data.chapter.gameLength;
  const gamePath = gameLength
    ? treePath.fromNodeList(ctrl.mainline.slice(0, gameLength + 1))
    : treePath.root;
  const isGameMove = !!gameLength && treePath.contains(gamePath, opts.path);
  const leavesGame = !treePath.contains(opts.path, gamePath);
  return h(
    `div#${elementId}.visible`,
    {
      hook: {
        ...onInsert(elm => {
          elm.addEventListener('contextmenu', e => {
            e.preventDefault();
            return false;
          });
          positionMenu(elm, coords);
        }),
        postpatch: (_, vnode) => positionMenu(vnode.elm as HTMLElement, coords),
      },
    },
    [
      h('p.title.inlined', nodeFullName(node)),
      ctrl.study
        ? h(
            'div.glyphs',
            baseGlyphs.map(glyph => {
              const active = (node.glyphs || []).map(g => g.id).includes(glyph.id);
              return h('a', {
                class: { active },
                attrs: { 'data-symbol': glyph.symbol, type: 'button', title: glyph.name },
                hook: bind('click', () => {
                  ctrl.study!.glyphForm.toggleGlyph(glyph.id, opts.path);
                }),
              });
            }),
          )
        : null,
      onMainline || !isNestedInsideNested(ctrl.tree, opts.path)
        ? null
        : action(icons.up, i18n('promoteVariation'), () => ctrl.promote(opts.path, false)),
      onMainline || leavesGame
        ? null
        : action(icons.right, i18n('makeMainLine'), () => ctrl.promote(opts.path, true)),
      isGameMove
        ? null
        : action(icons.trashBin, i18n('deleteFromHere'), () => ctrl.deleteNode(opts.path)),
    ]
      .concat(ctrl.study ? studyView.contextMenu(ctrl.study, opts.path, node) : [])
      .concat([
        onMainline && !isGameMove
          ? action(icons.exit, i18n('forceVariation'), () => ctrl.forceVariation(opts.path, true))
          : null,
      ]),
  );
}

export default function (e: MouseEvent | TouchEvent, opts: Opts): void {
  let pos = getPosition(e);
  if (pos === null) {
    if (opts.root.contextMenuPath) return;
    pos = { x: 0, y: 0 };
  }

  let el = document.getElementById(elementId);
  if (!el) {
    el = document.createElement('div');
    el.id = elementId;
    document.body.appendChild(el);
  }
  opts.root.contextMenuPath = opts.path;
  function close(e: MouseEvent) {
    if (e.button === 2) return; // right click
    opts.root.contextMenuPath = undefined;
    document.removeEventListener('click', close, false);
    document.getElementById(elementId)?.classList.remove('visible');
    opts.root.redraw();
  }
  document.addEventListener('click', close, false);
  el.innerHTML = '';
  patch(el, view(opts, pos));
}
