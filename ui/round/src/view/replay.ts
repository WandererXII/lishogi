import { icons } from 'common/icons';
import { isCol1 } from 'common/mobile';
import type { MaybeVNodes } from 'common/snabbdom';
import throttle from 'common/throttle';
import * as game from 'game';
import * as status from 'game/status';
import { renderResult } from 'game/view/result';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { analysisLink, copyUrlAction, type MoveMenu } from 'shogi/move-list/context-menu';
import { renderMoveTree } from 'shogi/move-list/tree';
import { bindMoves, scrollToPath } from 'shogi/move-list/view';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import type { RoundData } from '../interfaces';
import * as util from '../util';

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
  });
}

function renderMoves(ctrl: RoundController): MaybeVNodes {
  if (ctrl.mainline.length <= 1) return [];
  return [
    ...renderMoveTree({
      root: ctrl.tree.root,
      path: ctrl.path,
      offset: game.plyOffset(ctrl.data),
    }),
    renderGameResult(ctrl),
  ];
}

function moveMenu(ctrl: RoundController, path: Tree.Path): MoveMenu {
  const d = ctrl.data;
  const nodes = ctrl.tree.getNodeList(path);
  const node = nodes[nodes.length - 1];
  return {
    node,
    offset: game.plyOffset(d),
    items: [
      copyUrlAction(`/${d.game.id}/${d.player.color}#${node.ply}`),
      game.userAnalysable(d) ? analysisLink(d.game.variant.key, nodes, d.player.color) : null,
    ],
  };
}

function renderButtons(ctrl: RoundController) {
  const firstPly = ctrl.tree.root.ply;
  const ply = ctrl.node.ply;
  const lastPly = ctrl.lastNode().ply;
  return h(
    'div.buttons',
    {
      hook: util.bind(
        'mousedown',
        e => {
          const target = e.target as HTMLElement;
          const ply = Number.parseInt(target.getAttribute('data-ply') || '');
          if (!isNaN(ply)) ctrl.userJumpPly(ply);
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
      ...[
        [icons.first, firstPly],
        [icons.prev, ply - 1],
        [icons.next, ply + 1],
        [icons.last, lastPly],
      ].map((b, i) => {
        const toPly = b[1] as number;
        const enabled = toPly !== ply && toPly >= firstPly && toPly <= lastPly;
        return h('button.fbt', {
          class: { glowing: i === 3 && ctrl.isLate() },
          attrs: {
            disabled: !enabled,
            'data-icon': b[0],
            'data-ply': enabled ? toPly : '-',
          },
        });
      }),
    ],
  );
}

function initMessage(d: RoundData) {
  return game.playable(d) && d.game.plies === 0 && !d.player.spectator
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
      'data-ply': ctrl.node.ply + dir,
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
  const d = ctrl.data;
  const col1 = isCol1();
  const moves =
    ctrl.replayEnabledByPref() &&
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
          initMessage(d) ||
            (moves
              ? col1
                ? h('div.col1-moves', [
                    col1Button(ctrl, -1, icons.prev, ctrl.node === ctrl.tree.root),
                    moves,
                    col1Button(ctrl, 1, icons.next, !ctrl.replaying()),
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
