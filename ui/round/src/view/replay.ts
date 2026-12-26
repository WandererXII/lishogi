import { icons } from 'common/icons';
import { isCol1 } from 'common/mobile';
import type { MaybeVNodes } from 'common/snabbdom';
import throttle from 'common/throttle';
import * as game from 'game';
import * as status from 'game/status';
import { renderResult } from 'game/view/result';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { copyUrlAction, type MoveMenu, menuAction } from 'shogi/move-list/context-menu';
import { renderMoveTree } from 'shogi/move-list/tree';
import { bindMoves, scrollToPath } from 'shogi/move-list/view';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import * as util from '../util';
import { gameOverModal, hasGameOverModal } from './game-over-modal';

const autoScroll = throttle(100, (cont: HTMLElement, ctrl: RoundController) =>
  window.requestAnimationFrame(() => scrollToPath(cont, ctrl.path, isCol1())),
);

export function renderGameResult(ctrl: RoundController): VNode | undefined {
  const { game, player } = ctrl.data;
  if (!status.finished(ctrl.data) && !status.aborted(ctrl.data) && !status.paused(ctrl.data))
    return;
  return renderResult({
    variant: game.variant.key,
    status: game.status,
    winner: game.winner,
    isHandicap: isHandicap({ rules: game.variant.key, sfen: game.initialSfen }),
    player: player.spectator ? undefined : player.color,
    onClick: hasGameOverModal(ctrl.data) ? () => gameOverModal(ctrl.data) : undefined,
  });
}

function renderMoves(ctrl: RoundController): MaybeVNodes {
  if (!ctrl.tree.root.children.length) return [];
  return [
    ...renderMoveTree({
      root: ctrl.tree.root,
      path: ctrl.path,
      offset: game.plyOffset(ctrl.data),
      moveClasses: (_, path) => ({ unsaved: ctrl.forecast.isUnsaved(path) }),
    }),
    renderGameResult(ctrl),
  ];
}

function moveMenu(ctrl: RoundController, path: Tree.Path): MoveMenu {
  const d = ctrl.data;
  const nodes = ctrl.tree.getNodeList(path);
  const node = nodes[nodes.length - 1];
  const inGame = nodes.length <= ctrl.mainline.length && ctrl.mainline.includes(node);
  return {
    node,
    offset: game.plyOffset(d),
    items: [
      inGame ? copyUrlAction(`/${d.game.id}/${d.player.color}#${node.ply}`) : null,
      ctrl.forecast.isSaved(path) || ctrl.forecast.isUnsaved(path)
        ? menuAction(icons.trashBin, i18n('deleteFromHere'), () => ctrl.forecast.removeFrom(path))
        : null,
    ],
  };
}

function renderButtons(ctrl: RoundController) {
  const { path } = ctrl;
  const end = ctrl.gamePath();
  const jumps: { icon: string; enabled: boolean; jump: () => void }[] = [
    { icon: icons.first, enabled: path !== '', jump: () => ctrl.userJump('') },
    { icon: icons.prev, enabled: path !== '', jump: () => ctrl.userJumpPlyDelta(-1) },
    { icon: icons.next, enabled: ctrl.nextPath() !== path, jump: () => ctrl.userJumpPlyDelta(1) },
    {
      icon: icons.last,
      enabled: path !== end || ctrl.forecast.active,
      jump: ctrl.userJumpToEnd,
    },
  ];
  return h(
    'div.buttons',
    {
      hook: util.bind(
        'mousedown',
        e => {
          const target = e.target as HTMLElement;
          const index = Number.parseInt(target.getAttribute('data-jump') || '');
          if (!isNaN(index)) jumps[index].jump();
          else {
            const action =
              target.getAttribute('data-act') ||
              (target.parentNode as HTMLElement).getAttribute('data-act');
            if (action === 'flip') ctrl.flipNow();
          }
        },
        ctrl.redraw,
      ),
    },
    [
      h('button.fbt.flip', {
        class: { active: ctrl.flip },
        attrs: {
          title: i18n('flipBoard'),
          'data-act': 'flip',
          'data-icon': icons.loop,
        },
      }),
      ...jumps.map(({ icon, enabled }, i) =>
        h('button.fbt', {
          class: { glowing: i === 3 && ctrl.isLate() },
          attrs: {
            disabled: !enabled,
            'data-icon': icon,
            'data-jump': i,
          },
        }),
      ),
    ],
  );
}

function initMessage(ctrl: RoundController) {
  const d = ctrl.data;
  return !ctrl.forecast.hasVariations() &&
    game.playable(d) &&
    d.game.plies === 0 &&
    !d.player.spectator
    ? h('div.message', util.justIcon(icons.infoCircle), [
        h('div', [
          i18nFormatCapitalized(
            'youPlayAsX',
            colorName(
              d.player.color,
              isHandicap({ rules: d.game.variant.key, sfen: d.game.initialSfen }),
            ),
          ),
          ...(d.player.color === 'sente' ? [h('br'), h('strong', i18n('itsYourTurn'))] : []),
        ]),
      ])
    : null;
}

function col1Button(ctrl: RoundController, dir: number, icon: string, disabled: boolean) {
  return h('button.fbt', {
    attrs: {
      disabled: disabled,
      'data-icon': icon,
    },
    hook: util.bind(
      'mousedown',
      e => {
        e.preventDefault();
        ctrl.userJumpPlyDelta(dir);
        ctrl.redraw();
      },
      undefined,
      false,
    ),
  });
}

export function render(ctrl: RoundController): VNode | undefined {
  const col1 = isCol1();
  const moves =
    (ctrl.replayEnabledByPref() || ctrl.forecast.hasVariations()) &&
    h(
      `div.moves.move-list${col1 ? '' : '.tview2.tview2-column'}`,
      {
        hook: util.onInsert(el => {
          bindMoves(el, {
            jump: ctrl.userJump,
            menu: path => moveMenu(ctrl, path),
            redraw: ctrl.redraw,
          });
          if (col1) {
            ctrl.autoScroll = () => autoScroll(el, ctrl);
            ctrl.autoScroll();
          }
        }),
      },
      renderMoves(ctrl),
    );
  return ctrl.nvui
    ? undefined
    : h(
        'div.rmoves',
        {
          class: { impasse: ctrl.impasseHelp },
        },
        [
          renderButtons(ctrl),
          initMessage(ctrl) ||
            (moves
              ? col1
                ? h('div.col1-moves', [
                    col1Button(ctrl, -1, icons.prev, ctrl.node === ctrl.tree.root),
                    moves,
                    col1Button(ctrl, 1, icons.next, ctrl.nextPath() === ctrl.path),
                  ])
                : h(
                    'div.areplay',
                    {
                      hook: util.onInsert(el => {
                        if (!col1) {
                          ctrl.autoScroll = () => autoScroll(el, ctrl);
                          ctrl.autoScroll();
                        }
                      }),
                    },
                    moves,
                  )
              : renderGameResult(ctrl)),
        ],
      );
}
