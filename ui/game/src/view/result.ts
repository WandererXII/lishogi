import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
import { i18n, i18nFormatCapitalized } from 'i18n';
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
  active?: boolean;
  onClick?: () => void;
  onDetails?: () => void;
}

export function renderResult({
  variant,
  status,
  winner,
  isHandicap,
  player,
  active,
  onClick,
  onDetails,
}: Result): VNode {
  const text = statusView(variant, status, winner, isHandicap);
  return h(
    'div.result-wrap',
    {
      class: {
        victorious: !!player && winner === player,
        defeated: !!player && !!winner && winner !== player,
        active: !!active,
      },
    },
    h(
      'p.status',
      onClick ? { key: 'clickable', class: { clickable: true }, hook: bind('click', onClick) } : {},
      [
        h(
          'span',
          winner
            ? `${text}, ${i18nFormatCapitalized('xIsVictorious', colorName(winner, isHandicap))}`
            : text,
        ),
        onDetails
          ? h('button.result-details', {
              attrs: {
                type: 'button',
                title: i18n('gameOver'),
                'aria-label': i18n('gameOver'),
                'data-icon': icons.infoCircle,
              },
              hook: bind('click', e => {
                e.stopPropagation();
                onDetails();
              }),
            })
          : null,
      ],
    ),
  );
}
