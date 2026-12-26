import { defined } from 'common/common';
import type { MaybeVNode, MaybeVNodes } from 'common/snabbdom';
import { type Classes, h, type VNode } from 'snabbdom';
import { renderEval } from '../eval';
import { notationsWithColor } from '../notation';

export type Score = Pick<Tree.EvalBase, 'cp' | 'mate'>;

export interface MoveOpts {
  score?: Score;
  showGlyphs?: boolean;
  movetime?: string;
}

const glyphClassIds: Record<string, Tree.GlyphId> = {
  'good-move': 1,
  mistake: 2,
  brilliant: 3,
  blunder: 4,
  interesting: 5,
  inaccuracy: 6,
};

export function glyphClasses(glyphs: Tree.Glyph[] = []): Classes {
  const classes: Classes = {};
  for (const name in glyphClassIds)
    classes[name] = glyphs.some(glyph => glyph.id === glyphClassIds[name]);
  return classes;
}

// local glyphs are shown even when `showGlyphs` hides the other ones
export function shownGlyphs(node: Tree.Node, showGlyphs?: boolean): Tree.Glyph[] {
  return node.localGlyphs ?? (showGlyphs ? node.glyphs : undefined) ?? [];
}

export function renderPly(ply: Ply, offset = 0): string {
  return `${ply - (offset % 2)}`;
}

export function renderIndex(ply: Ply, offset?: number, withDot = false): VNode {
  return h('index', renderPly(ply, offset) + (withDot ? '.' : ''));
}

export function renderNotation(node: Pick<Tree.Node, 'ply' | 'notation'>): VNode {
  const colorIcon = notationsWithColor() ? `.color-icon.${node.ply % 2 ? 'sente' : 'gote'}` : '';
  return h(`move-notation${colorIcon}`, node.notation);
}

export function renderMove(node: Tree.Node, opts: MoveOpts): MaybeVNodes {
  const glyphs = shownGlyphs(node, opts.showGlyphs);
  return [
    renderNotation(node),
    glyphs.length ? renderGlyphs(glyphs) : undefined,
    opts.score && renderScore(opts.score),
    opts.movetime ? h('movetime', opts.movetime) : undefined,
  ];
}

function renderGlyphs(glyphs: Tree.Glyph[]): VNode {
  return h(
    'span.glyphs',
    glyphs.map(glyph => h('glyph', { attrs: { title: glyph.name } }, glyph.symbol)),
  );
}

function renderScore({ cp, mate }: Score): MaybeVNode {
  if (defined(cp)) return h('eval', renderEval(cp));
  return defined(mate) ? h('eval', `#${mate}`) : undefined;
}
