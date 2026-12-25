import throttle from 'common/throttle';
import { h, type VNode } from 'snabbdom';
import { bindContextMenu, type MoveMenu } from './context-menu';
import { type MoveTreeOpts, renderMoveTree } from './tree';

interface MoveActions {
  jump: (path: Tree.Path) => void;
  menu: (path: Tree.Path) => MoveMenu;
  redraw: () => void;
}

interface MoveListOpts extends MoveTreeOpts, MoveActions {
  // holder of the scroll flag, which is reset once the list has scrolled
  scroll: { autoScrollRequested: boolean };
}

const scrollMax = 99999;

export function renderMoveList(opts: MoveListOpts): VNode {
  const { scroll, path } = opts;
  return h(
    'div.move-list.tview2.tview2-column',
    {
      hook: {
        insert: vnode => {
          const el = vnode.elm as HTMLElement;
          autoScroll(el, path);
          bindMoves(el, opts);
        },
        postpatch: (_, vnode) => {
          if (!scroll.autoScrollRequested) return;
          autoScroll(vnode.elm as HTMLElement, path);
          scroll.autoScrollRequested = false;
        },
      },
    },
    renderMoveTree(opts),
  );
}

export function bindMoves(el: HTMLElement, { jump, menu, redraw }: MoveActions): void {
  el.addEventListener('mousedown', e => {
    if (e.button !== 0) return; // only touch or left click
    const path = eventPath(e);
    if (!path) return;
    jump(path);
    redraw();
  });
  bindContextMenu(el, eventPath, menu, redraw);
}

function eventPath(e: Event): Tree.Path | null {
  return (e.target as HTMLElement).closest('move')?.getAttribute('p') ?? null;
}

export function scrollToPath(cont: HTMLElement, path: Tree.Path, horizontal = false): void {
  const active = cont.querySelector<HTMLElement>('move.active');
  const position = active ? activePosition(cont, active, horizontal) : path ? scrollMax : 0;
  if (horizontal) cont.scrollLeft = position;
  else cont.scrollTop = position;
}

function activePosition(cont: HTMLElement, active: HTMLElement, horizontal: boolean): number {
  const contRect = cont.getBoundingClientRect();
  const rect = active.getBoundingClientRect();
  const start = horizontal
    ? rect.left - contRect.left + cont.scrollLeft
    : rect.top - contRect.top + cont.scrollTop;
  // at the last move show what follows it, like the result, but keep the move visible
  if (isLastMainlineMove(active)) return start;
  const freeSpace = horizontal ? contRect.width - rect.width : contRect.height - rect.height;
  return start - freeSpace / 2;
}

function isLastMainlineMove(move: HTMLElement): boolean {
  return move.matches('.move-list > move:last-of-type');
}

const autoScroll = throttle(150, (el: HTMLElement, path: Tree.Path) => {
  if (el.parentElement) scrollToPath(el.parentElement, path);
});
