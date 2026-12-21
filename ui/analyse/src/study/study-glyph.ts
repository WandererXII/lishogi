import { bind } from 'common/snabbdom';
import { allGlyphs, positionGlyphs } from 'shogi/glyphs';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';

export interface GlyphCtrl {
  root: AnalyseCtrl;
  toggleGlyph(id: Tree.GlyphId, path: Tree.Path): void;
  redraw(): void;
}

function glyphClass(id: number) {
  switch (id) {
    case 6:
      return 'inaccuracy';
    case 5:
      return 'interesting';
    case 4:
      return 'blunder';
    case 3:
      return 'brilliant';
    case 2:
      return 'mistake';
    case 1:
      return 'good-move';
    default:
      return 'other';
  }
}

function renderGlyph(ctrl: GlyphCtrl, node: Tree.Node) {
  return (glyph: Tree.Glyph) =>
    h(
      `button.g-${glyphClass(glyph.id)}`,
      {
        hook: bind('click', _ => ctrl.toggleGlyph(glyph.id, ctrl.root.path), ctrl.redraw),
        attrs: { 'data-symbol': glyph.symbol, type: 'button' },
        class: {
          active: !!node.glyphs && !!node.glyphs.find(g => g.id === glyph.id),
        },
      },
      [glyph.name],
    );
}

export function ctrl(root: AnalyseCtrl): GlyphCtrl {
  return {
    root,
    // not throttled: every toggle counts
    toggleGlyph(id, path) {
      root.study!.makeChange('toggleGlyph', { id, ch: root.study!.data.chapter.id, path });
    },
    redraw: root.redraw,
  };
}

export function viewDisabled(why: string): VNode {
  return h('div.study__glyphs', [h('div.study__message', why)]);
}

export function view(ctrl: GlyphCtrl): VNode {
  const node = ctrl.root.node;

  return h('div.study__glyphs', [
    h('div.move', allGlyphs.move.map(renderGlyph(ctrl, node))),
    h('div.position', positionGlyphs(ctrl.root.isHandicap()).map(renderGlyph(ctrl, node))),
    h('div.observation', allGlyphs.observation.map(renderGlyph(ctrl, node))),
  ]);
}
