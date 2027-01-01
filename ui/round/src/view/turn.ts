import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { isHandicap } from 'shogiops/handicaps';
import type RoundController from '../ctrl';

export function turnText(ctrl: RoundController): string {
  const { game, player } = ctrl.data;
  return !player.spectator && game.player === player.color
    ? i18n('yourTurn')
    : i18nFormatCapitalized(
        'xPlays',
        colorName(game.player, isHandicap({ rules: game.variant.key, sfen: game.initialSfen })),
      );
}
