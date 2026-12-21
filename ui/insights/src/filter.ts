import {
  type InsightCustom,
  type InsightFilter,
  type InsightFilterOptions,
  type InsightFilterWithoutCustom,
  variants,
} from './types';

export function defaultFilter(isBot: boolean): InsightFilter {
  return {
    since: (isBot ? 90 : 365).toString(),
    variant: 'standard',
    color: 'both',
    rated: 'both',
    computer: 'no',
    custom: {
      type: 'game',
      x: 'color',
      y: 'nbOfMovesAndDrops',
    },
  };
}

export function filterOptions<K extends keyof InsightFilterWithoutCustom>(
  key: K,
): InsightFilterWithoutCustom[K][] {
  return allOptions[key] as InsightFilterWithoutCustom[K][];
}
export const allOptions: InsightFilterOptions = {
  since: [7, 30, 90, 365].map(n => n.toString()),
  variant: variants,
  color: ['both', 'sente', 'gote'],
  rated: ['both', 'yes', 'no'],
  computer: ['both', 'yes', 'no'],
};

// first x is the default
export const customAxes: Record<InsightCustom['type'], { x: string[]; y: string[] }> = {
  game: {
    x: [
      'color',
      'outcomes',
      'status',
      'rated',
      'weekday',
      'timeOfDay',
      'accuracy',
      'earlyBishopExchange',
    ],
    y: [
      'accuracy',
      'nbOfMovesAndDrops',
      'nbOfCaptures',
      'nbOfPromotions',
      'opponentRating',
      'opponentRatingDiff',
      'totalTimeOfMovesAndDrops',
      'outcomes',
      'nbOfGames',
    ],
  },
  moves: {
    x: ['roles', 'times', 'accuracy', 'capture', 'promotion', 'movesAndDrops'],
    y: [
      'accuracy',
      'totalTimeOfMovesAndDrops',
      'nbOfCaptures',
      'nbOfPromotions',
      'nbOfMovesAndDrops',
    ],
  },
};
