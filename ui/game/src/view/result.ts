import { bind } from 'common/snabbdom';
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
  onClick?: () => void;
}

export function renderResult({
  variant,
  status,
  winner,
  isHandicap,
  player,
  onClick,
}: Result): VNode {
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
      onClick ? { key: 'clickable', class: { clickable: true }, hook: bind('click', onClick) } : {},
      winner
        ? `${text}, ${i18nFormatCapitalized('xIsVictorious', colorName(winner, isHandicap))}`
        : text,
    ),
  );
}
