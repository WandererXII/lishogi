import type { MaybeVNodes } from 'common/snabbdom';
import { type Classes, h, type VNode } from 'snabbdom';
import { ops as treeOps, path as treePath } from 'tree';
import { type CommentOpts, renderInlineComments, renderMainlineComments } from './comments';
import { isMenuOpenAt } from './context-menu';
import { glyphClasses, renderIndex, renderMove, type Score, shownGlyphs } from './move';

export type Conceal = 'conceal' | 'hide' | null;

export interface MoveTreeOpts {
  root: Tree.Node;
  path: Tree.Path;
  // false when something after the moves is selected, like the result
  active?: boolean;
  // marked move, e.g. where the game or the puzzle currently is
  currentPath?: Tree.Path;
  // see `plyOffset` in game/game
  offset?: number;
  showGlyphs?: boolean;
  comments?: CommentOpts;
  score?: (node: Tree.Node) => Score | undefined;
  movetime?: (node: Tree.Node, path: Tree.Path) => string | undefined;
  conceal?: (path: Tree.Path, node: Tree.Node) => Conceal;
  moveClasses?: (node: Tree.Node, path: Tree.Path, isMainline: boolean) => Classes;
  moveTitle?: (node: Tree.Node) => string | undefined;
  // text shown instead of a variation
  lineReplacement?: (node: Tree.Node, parentPath: Tree.Path) => string | undefined;
}

interface Position {
  parent: Tree.Node;
  parentPath: Tree.Path;
  isMainline: boolean;
  conceal?: Conceal;
  noConceal?: boolean;
  inline?: Tree.Node;
  truncate?: number;
}

export function renderMoveTree(opts: MoveTreeOpts): MaybeVNodes {
  const { root } = opts;
  const comments = renderMainlineComments(root, root, opts.comments);
  return [
    comments.length ? h('interrupt', comments) : null,
    ...renderChildren(opts, {
      parent: root,
      parentPath: treePath.root,
      isMainline: true,
    }),
  ];
}

// renders the children of `pos.parent`
function renderChildren(opts: MoveTreeOpts, pos: Position): MaybeVNodes {
  const { children } = pos.parent;
  const main = children[0];
  if (!main) return [];
  const conceal = pos.noConceal
    ? null
    : pos.conceal || opts.conceal?.(pos.parentPath + main.id, main);
  if (conceal === 'hide') return [];
  if (pos.isMainline) return renderMainline(opts, { ...pos, conceal });
  if (!children[1]) return renderMoveAndChildrenOf(opts, main, pos);
  return renderInlined(opts, pos) || [renderLines(opts, children, pos)];
}

function renderMainline(
  opts: MoveTreeOpts,
  { parent, parentPath, conceal }: Position,
): MaybeVNodes {
  const [main, ...variations] = parent.children;
  const forced = !!main.forceVariation;
  const pos: Position = { parent, parentPath, isMainline: !forced, conceal };
  const index = renderIndex(main.ply, opts.offset);
  const comments = renderMainlineComments(main, parent, opts.comments, [
    main.ply % 2 ? 'sente' : 'gote',
    ...(conceal ? [conceal] : []),
  ]);

  if (!variations.length && !comments.length && !forced)
    return [index, ...renderMoveAndChildrenOf(opts, main, pos)];

  return [
    index,
    forced ? h('move.empty', '') : renderMoveOf(opts, main, pos),
    h('interrupt.inlined', [
      ...comments,
      renderLines(opts, forced ? parent.children : variations, { ...pos, noConceal: !conceal }),
    ]),
    ...(forced
      ? []
      : renderChildren(opts, {
          parent: main,
          parentPath: parentPath + main.id,
          isMainline: true,
          conceal,
        })),
  ];
}

// Two branches, the second one without sub-branches: `main (second) main...`
function renderInlined(
  opts: MoveTreeOpts,
  { parent, parentPath, noConceal }: Position,
): MaybeVNodes | undefined {
  const [main, second, third] = parent.children;
  if (third || treeOps.hasBranching(second, 6)) return;
  return renderMoveAndChildrenOf(opts, main, {
    parent,
    parentPath,
    isMainline: false,
    noConceal,
    inline: second,
  });
}

function renderLines(
  opts: MoveTreeOpts,
  nodes: Tree.Node[],
  { parent, parentPath, noConceal }: Position,
): VNode {
  return h(
    'lines',
    { class: { single: !nodes[1] } },
    nodes.map(node =>
      h(
        'line',
        opts.lineReplacement?.(node, parentPath) ||
          renderMoveAndChildrenOf(opts, node, {
            parent,
            parentPath,
            isMainline: false,
            noConceal,
            truncate:
              node.comp && !treePath.contains(opts.path, parentPath + node.id) ? 3 : undefined,
          }),
      ),
    ),
  );
}

function renderMoveAndChildrenOf(opts: MoveTreeOpts, node: Tree.Node, pos: Position): MaybeVNodes {
  const { parent, parentPath, isMainline, noConceal, inline, truncate } = pos;
  const path = parentPath + node.id;
  if (truncate === 0) return [h('move', { attrs: { p: path } }, h('index', '[...]'))];
  return [
    renderMoveOf(opts, node, pos),
    ...renderInlineComments(node, parent, opts.comments),
    inline &&
      h(
        'inline',
        renderMoveAndChildrenOf(opts, inline, {
          parent,
          parentPath,
          isMainline: false,
          noConceal,
          truncate,
        }),
      ),
    ...renderChildren(opts, {
      parent: node,
      parentPath: path,
      isMainline,
      noConceal,
      truncate: truncate ? truncate - 1 : undefined,
    }),
  ];
}

function renderMoveOf(
  opts: MoveTreeOpts,
  node: Tree.Node,
  { parentPath, isMainline, conceal }: Position,
): VNode {
  const path = parentPath + node.id;
  const { showGlyphs } = opts;
  return h(
    'move',
    {
      attrs: { p: path, title: opts.moveTitle?.(node) ?? false },
      class: {
        active: path === opts.path && opts.active !== false,
        current: path === opts.currentPath,
        'context-menu': isMenuOpenAt(path),
        ...glyphClasses(shownGlyphs(node, showGlyphs)),
        ...opts.moveClasses?.(node, path, isMainline),
        ...(conceal ? { [conceal]: true } : {}),
      },
    },
    isMainline
      ? renderMove(node, {
          showGlyphs,
          score: opts.score?.(node),
          movetime: opts.movetime?.(node, path),
        })
      : [renderIndex(node.ply, opts.offset, true), ...renderMove(node, { showGlyphs })],
  );
}
