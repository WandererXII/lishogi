import { renderCeval, renderPvs } from 'ceval/view';
import { boardControls } from 'common/board-controls';
import { icons } from 'common/icons';
import { isCol1 } from 'common/mobile';
import type { MaybeVNodes } from 'common/snabbdom';
import throttle from 'common/throttle';
import * as game from 'game';
import * as status from 'game/status';
import { renderResult } from 'game/view/result';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { localGlyphMenu } from 'shogi/glyphs';
import { copyUrlAction, type MoveMenu, menuAction } from 'shogi/move-list/context-menu';
import { renderMoveTree } from 'shogi/move-list/tree';
import { bindMoves, scrollToPath } from 'shogi/move-list/view';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import { path as treePath } from 'tree';
import type RoundController from '../ctrl';
import * as util from '../util';
import { boardMenu, hasActions } from './button';
import renderExpiration from './expiration';
import { gameOverModal, hasGameOverModal } from './game-over-modal';
import { turnText } from './turn';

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
    active: ctrl.atResult,
    onClick: status.paused(ctrl.data) ? undefined : ctrl.jumpToResult,
    onDetails: hasGameOverModal(ctrl.data) ? () => gameOverModal(ctrl.data) : undefined,
  });
}

function renderMoves(ctrl: RoundController): MaybeVNodes {
  if (!ctrl.tree.root.children.length) return [];
  const col1 = isCol1();
  const gamePath = ctrl.gamePath();
  return [
    ...renderMoveTree({
      root: ctrl.tree.root,
      path: ctrl.path,
      active: !ctrl.atResult,
      offset: game.plyOffset(ctrl.data),
      score: col1 ? undefined : node => node.ceval,
      movetime: col1
        ? undefined
        : (node, path) =>
            treePath.contains(gamePath, path) ? ctrl.moveTimes.render(node.ply) : undefined,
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
      localGlyphMenu(node, true, glyphs => ctrl.setLocalGlyphs(glyphs, path)),
      inGame ? copyUrlAction(`/${d.game.id}/${d.player.color}#${node.ply}`) : null,
      ctrl.forecast.isSaved(path) || ctrl.forecast.isUnsaved(path)
        ? menuAction(icons.trashBin, i18n('deleteFromHere'), () => ctrl.forecast.removeFrom(path))
        : null,
      ctrl.variations.includes(path)
        ? menuAction(icons.trashBin, i18n('deleteFromHere'), () => ctrl.variations.removeFrom(path))
        : null,
    ],
  };
}

export function renderControls(ctrl: RoundController): VNode {
  const toStart = () => ctrl.path !== '';
  const toNext = () => ctrl.nextPath() !== ctrl.path || ctrl.canJumpToResult();
  const toEnd = () =>
    ctrl.path !== ctrl.gamePath() || ctrl.forecast.active || ctrl.canJumpToResult();
  // the click handlers are bound only once, so they have to check the current state
  const jump = (enabled: () => boolean, click: () => void) => ({
    click: () => {
      if (enabled()) click();
    },
    disabled: !enabled(),
  });
  const canOpenMenu = hasActions(ctrl);
  const menuOpen = canOpenMenu && ctrl.boardMenu.open;
  return h('div.round__app__controls', [
    boardControls({
      col1: [],
      col2: {
        left: {
          act: 'flip',
          title: i18n('flipBoard'),
          icon: icons.loop,
          cls: { active: ctrl.flip },
        },
        right: {
          act: 'menu',
          title: i18n('menu'),
          icon: icons.menu,
          expanded: menuOpen,
          cls: { active: menuOpen, disabled: !canOpenMenu },
        },
      },
      onClick(act) {
        if (act === 'flip') ctrl.flipNow();
        else if (act === 'menu' && hasActions(ctrl)) {
          ctrl.boardMenu.open = !ctrl.boardMenu.open;
          ctrl.redraw();
        }
      },
      jumps: {
        first: jump(toStart, () => ctrl.userJump('')),
        prev: jump(toStart, () => ctrl.userJumpPlyDelta(-1)),
        next: jump(toNext, () => ctrl.userJumpPlyDelta(1)),
        last: { ...jump(toEnd, ctrl.userJumpToEnd), glowing: ctrl.isLate() },
        redraw: ctrl.redraw,
      },
    }),
    boardMenu(ctrl),
  ]);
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

// unlimited games have no clock to show it in
function renderTurn(ctrl: RoundController): VNode | undefined {
  const d = ctrl.data;
  if (d.clock || d.correspondence || !game.playable(d)) return;
  return h('div.turn', turnText(ctrl));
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
  const ceval = ctrl.ceval.instance;
  const moves =
    (ctrl.replayEnabledByPref() || ctrl.forecast.hasVariations() || ctrl.variations.exist()) &&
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
  const message = initMessage(ctrl);
  const expiration = ceval ? undefined : renderExpiration(ctrl);
  // the countdown to the first move takes the bar over, the message is then shown below it
  const messageInBar = !col1 && !ceval && !expiration;
  return ctrl.nvui
    ? undefined
    : h(
        'div.rmoves',
        {
          class: { impasse: ctrl.impasseHelp },
        },
        [
          h(
            'div.ceval-bar',
            ceval
              ? renderCeval(ceval)
              : expiration || (messageInBar ? message || renderTurn(ctrl) : null),
          ),
          ceval ? renderPvs(ceval) : null,
          (!messageInBar && message) ||
            (moves
              ? col1
                ? h('div.col1-moves', [
                    col1Button(ctrl, -1, icons.prev, ctrl.node === ctrl.tree.root),
                    moves,
                    col1Button(
                      ctrl,
                      1,
                      icons.next,
                      ctrl.nextPath() === ctrl.path && !ctrl.canJumpToResult(),
                    ),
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
