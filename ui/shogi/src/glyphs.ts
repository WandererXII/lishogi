import { i18n } from 'i18n';

export const allGlyphs: Tree.Glyph[] = [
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
