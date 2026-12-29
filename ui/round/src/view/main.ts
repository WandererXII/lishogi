import { renderGauge } from 'ceval/view';
import { hasTouchEvents } from 'common/mobile';
import type { MaybeVNode } from 'common/snabbdom';
import stepwiseScroll from 'common/wheel';
import type { Player } from 'game/interfaces';
import { i18n } from 'i18n';
import { render as keyboardMove } from 'keyboard-move';
import { engineNameFromCode } from 'shogi/engine-name';
import { impasseModal } from 'shogi/impasse-modal';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import * as shogiground from '../ground';
import * as keyboard from '../keyboard';
import * as util from '../util';
import { renderTable } from './table';

export function main(ctrl: RoundController): VNode {
  const d = ctrl.data;

  return ctrl.nvui
    ? ctrl.nvui.render(ctrl)
    : h(
        `div.${ctrl.opts.klasses.join('.')}`,
        {
          class: {
            'move-confirm': !!ctrl.usiToSubmit,
            'pro-mode': !!d.game.isProMode,
            premoving: ctrl.forecast.phase() === 'live',
            'premoving-game-moved': ctrl.forecast.active && ctrl.forecast.phase() !== 'live',
            'moves-opponent': ctrl.forecast.movesOpponent(),
          },
        },
        [
          h(
            'div.round__app__board',
            h(
              `div.round__app__board-inner.main-board.v-${d.game.variant.key}`,
              {
                hook:
                  hasTouchEvents || window.lishogi.storage.get('scrollMoves') == '0'
                    ? undefined
                    : util.bind(
                        'wheel',
                        stepwiseScroll((e: WheelEvent, scroll: boolean) => {
                          if (!ctrl.isPlaying()) {
                            const target = e.target as HTMLElement;
                            if (target.tagName !== 'SG-PIECES') return;
                            e.preventDefault();
                            if (e.deltaY > 0 && scroll) keyboard.next(ctrl);
                            else if (e.deltaY < 0 && scroll) keyboard.prev(ctrl);
                            ctrl.redraw();
                          }
                        }),
                        undefined,
                        false,
                      ),
              },
              shogiground.renderBoard(ctrl),
            ),
          ),
          ctrl.ceval.instance ? renderGauge(ctrl.ceval.instance) : null,
          ...renderTable(ctrl),
          ctrl.keyboardMove ? keyboardMove(ctrl.keyboardMove) : null,
          ctrl.impasseHelp ? renderImpasse(ctrl) : null,
        ],
      );
}

function renderImpasse(ctrl: RoundController): MaybeVNode {
  const { game, player, opponent } = ctrl.data;
  const names = { [player.color]: username(player), [opponent.color]: username(opponent) };
  return impasseModal({
    rules: game.variant.key,
    sfen: ctrl.lastNode().sfen,
    initialSfen: game.initialSfen,
    names: names as Record<Color, string>,
    onClose() {
      ctrl.impasseHelp = false;
      ctrl.redraw();
    },
  });
}

function username(player: Player): string {
  return player.user
    ? player.user.username
    : player.name || (player.ai ? engineNameFromCode(player.aiCode) : i18n('anonymousUser'));
}
