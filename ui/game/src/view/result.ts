import { i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { h, type VNode } from 'snabbdom';
import type { Status } from '../interfaces';
import statusView from './status';

interface Result {
  variant: VariantKey;
  status: Status;
  winner: Color | undefined;
  isHandicap: boolean;
  // colors the result as a win or a loss
  player?: Color;
}

export function renderResult({ variant, status, winner, isHandicap, player }: Result): VNode {
  const text = statusView(variant, status, winner, isHandicap);
  return h(
    'div.result-wrap',
    {
      class: {
        victorious: !!player && winner === player,
        defeated: !!player && !!winner && winner !== player,
      },
    },
    h(
      'p.status',
      winner
        ? `${text}, ${i18nFormatCapitalized('xIsVictorious', colorName(winner, isHandicap))}`
        : text,
    ),
  );
}
