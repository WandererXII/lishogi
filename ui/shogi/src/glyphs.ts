import { bind } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { glyphClasses, shownGlyphs } from './move-list/move';

const allGlyphs: Tree.Glyph[] = [
  {
    id: 1,
    symbol: '!',
    name: i18n('goodMove'),
  },
  {
    id: 2,
    symbol: '?',
    name: i18n('mistake'),
  },
  {
    id: 4,
    symbol: '??',
    name: i18n('blunder'),
  },
  {
    id: 3,
    symbol: '!!',
    name: i18n('brilliantMove'),
  },
  {
    id: 5,
    symbol: '!?',
    name: i18n('study:interestingMove'),
  },
  {
    id: 6,
    symbol: '?!',
    name: i18n('study:dubiousMove'),
  },
];

export function glyphMenu(current: Tree.Glyph[], toggle: (glyph: Tree.Glyph) => void): VNode {
  return h(
    'div.glyphs',
    allGlyphs.map(glyph =>
      h('a', {
        class: { ...glyphClasses([glyph]), active: current.some(g => g.id === glyph.id) },
        attrs: { 'data-symbol': glyph.symbol, type: 'button', title: glyph.name },
        hook: bind('click', () => toggle(glyph)),
      }),
    ),
  );
}

export function localGlyphMenu(
  node: Tree.Node,
  showGlyphs: boolean,
  set: (glyphs: Tree.Glyph[]) => void,
): VNode {
  const current = shownGlyphs(node, showGlyphs);
  return glyphMenu(current, glyph => set(current.some(g => g.id === glyph.id) ? [] : [glyph]));
}
