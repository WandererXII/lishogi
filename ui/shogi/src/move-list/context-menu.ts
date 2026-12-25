import { icons } from 'common/icons';
import { analysis } from 'common/links';
import { bindMobileTapHold } from 'common/mobile';
import { bind, type MaybeVNodes, onInsert } from 'common/snabbdom';
import { i18n } from 'i18n';
import { attributesModule, classModule, h, init, type VNode } from 'snabbdom';
import { renderNotation, renderPly } from './move';

export interface MoveMenu {
  node: Tree.Node;
  offset?: number;
  items: MaybeVNodes;
}

interface Coords {
  x: number;
  y: number;
}

const elementId = 'move-menu';
// the server reads no more moves than this from an analysis link
const maxLinkMoves = 300;

const patch = init([classModule, attributesModule]);

let openPath: Tree.Path | undefined;
let closeMenu: (() => void) | undefined;

export function isMenuOpenAt(path: Tree.Path): boolean {
  return path === openPath;
}

export function menuAction(icon: string, text: string, handler: () => void): VNode {
  return h('a', { attrs: { 'data-icon': icon }, hook: bind('click', handler) }, text);
}

export function copyUrlAction(path: string): VNode {
  return menuAction(icons.copy, i18n('copyUrl'), () => {
    navigator.clipboard.writeText(window.location.origin + path);
  });
}

// opens the analysis board with the moves of `nodes`, which start with the root
export function analysisLink(variant: VariantKey, nodes: Tree.Node[], color: Color): VNode {
  const [root, ...moves] = nodes;
  const last = nodes[nodes.length - 1];
  const href =
    moves.length > maxLinkMoves
      ? analysis(variant, last.sfen, undefined, color)
      : analysis(
          variant,
          root.sfen,
          moves.map(n => n.usi!),
          color,
          last.ply,
        );
  return h(
    'a',
    { attrs: { 'data-icon': icons.microscope, href, target: '_blank' } },
    i18n('analysis'),
  );
}

export function bindContextMenu(
  el: HTMLElement,
  pathOf: (e: Event) => Tree.Path | null,
  menu: (path: Tree.Path) => MoveMenu,
  redraw: () => void,
): void {
  const open = (e: MouseEvent | TouchEvent) => {
    const path = pathOf(e);
    if (!path) return;
    openMenu(path, menu(path), getPosition(e), redraw);
    return false;
  };
  el.oncontextmenu = open;
  bindMobileTapHold(el, open);
}

function openMenu(path: Tree.Path, menu: MoveMenu, coords: Coords, redraw: () => void): void {
  closeMenu?.();

  let el = document.getElementById(elementId);
  if (!el) {
    el = document.createElement('div');
    document.body.appendChild(el);
  }
  el.innerHTML = '';
  patch(el, renderMenu(menu, coords));

  const onClick = (e: MouseEvent) => {
    if (e.button !== 2) closeMenu?.();
  };
  closeMenu = () => {
    openPath = closeMenu = undefined;
    document.removeEventListener('click', onClick);
    document.getElementById(elementId)?.classList.remove('visible');
    redraw();
  };
  document.addEventListener('click', onClick);
  openPath = path;
  redraw();
}

function renderMenu({ node, offset, items }: MoveMenu, coords: Coords): VNode {
  return h(
    `div#${elementId}.visible`,
    {
      hook: {
        ...onInsert(el => {
          el.addEventListener('contextmenu', e => e.preventDefault());
          positionMenu(el, coords);
        }),
        postpatch: (_, vnode) => positionMenu(vnode.elm as HTMLElement, coords),
      },
    },
    [h('p.title.inlined', [`${renderPly(node.ply, offset)}. `, renderNotation(node)]), ...items],
  );
}

function getPosition(e: MouseEvent | TouchEvent): Coords {
  const { pageX, pageY } = 'touches' in e ? e.touches[0] : e;
  return { x: pageX, y: pageY };
}

function positionMenu(menu: HTMLElement, coords: Coords): void {
  // page coordinates
  const minX = window.scrollX;
  const minY = window.scrollY;
  const maxX = minX + window.innerWidth - menu.offsetWidth - 4;
  const maxY = minY + window.innerHeight - menu.offsetHeight - 4;

  menu.style.left = `${Math.max(minX, Math.min(coords.x, maxX))}px`;
  menu.style.top = `${Math.max(minY, Math.min(coords.y, maxY))}px`;
}
