import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from './color-name';

interface AllGlyphs {
  move: Tree.Glyph[];
  observation: Tree.Glyph[];
}

export const baseGlyphs: Tree.Glyph[] = [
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
];

export const allGlyphs: AllGlyphs = {
  move: [
    ...baseGlyphs,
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
    {
      id: 7,
      symbol: '□',
      name: i18n('study:onlyMove'),
    },
    {
      id: 22,
      symbol: '⨀',
      name: i18n('study:zugzwang'),
    },
  ],
  observation: [
    {
      id: 146,
      symbol: 'N',
      name: i18n('study:novelty'),
    },
    {
      id: 32,
      symbol: '↑↑',
      name: i18n('study:development'),
    },
    {
      id: 36,
      symbol: '↑',
      name: i18n('study:initiative'),
    },
    {
      id: 40,
      symbol: '→',
      name: i18n('study:attack'),
    },
    {
      id: 132,
      symbol: '⇆',
      name: i18n('study:counterplay'),
    },
    {
      id: 138,
      symbol: '⊕',
      name: i18n('study:timeTrouble'),
    },
    {
      id: 44,
      symbol: '=∞',
      name: i18n('study:withCompensation'),
    },
    {
      id: 140,
      symbol: '∆',
      name: i18n('study:withTheIdea'),
    },
  ],
};

// built on call: labels 14-19 depend on the colour-name pref and handicap naming
export function positionGlyphs(isHandicap: boolean): Tree.Glyph[] {
  const sente = colorName('sente', isHandicap);
  const gote = colorName('gote', isHandicap);
  return [
    {
      id: 10,
      symbol: '=',
      name: i18n('study:equalPosition'),
    },
    {
      id: 13,
      symbol: '∞',
      name: i18n('study:unclearPosition'),
    },
    {
      id: 14,
      symbol: '⩲',
      name: i18nFormatCapitalized('study:xIsSlightlyBetter', sente),
    },
    {
      id: 15,
      symbol: '⩱',
      name: i18nFormatCapitalized('study:xIsSlightlyBetter', gote),
    },
    {
      id: 16,
      symbol: '±',
      name: i18nFormatCapitalized('study:xIsBetter', sente),
    },
    {
      id: 17,
      symbol: '∓',
      name: i18nFormatCapitalized('study:xIsBetter', gote),
    },
    {
      id: 18,
      symbol: '+−',
      name: i18nFormatCapitalized('study:xIsWinning', sente),
    },
    {
      id: 19,
      symbol: '-+',
      name: i18nFormatCapitalized('study:xIsWinning', gote),
    },
  ];
}
