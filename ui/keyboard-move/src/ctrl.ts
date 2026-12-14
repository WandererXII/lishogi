import { loadLishogiScript } from 'common/assets';
import { onInsert } from 'common/snabbdom';
import { i18nFormat } from 'i18n';
import { anim } from 'shogiground/anim';
import type { Api as SgApi } from 'shogiground/api';
import { userDrop, userMove } from 'shogiground/board';
import { unpromoteForHand } from 'shogiops/position/util';
import type { Role, Square } from 'shogiops/types';
import { h, type VNode } from 'snabbdom';

export type KeyboardMoveHandler = (
  variant: VariantKey,
  sfen: Sfen,
  lastSquare: Square | undefined,
  yourMove: boolean,
) => void;

interface ClockController {
  millisOf: (color: Color) => number;
}
export interface KeyboardMove {
  move(orig: Key, dest: Key, promotion: boolean): void;
  drop(key: Key, role: Role): void;
  sg: SgApi;
  update(step: Step): void;
  registerHandler(h: KeyboardMoveHandler | undefined): void;
  hasFocus(): boolean;
  setFocus(v: boolean): void;
  confirmMove(): void;
  jump(delta: number): void;
  clock(): ClockController | undefined;
  draw(): void;
  next(): void;
  vote(v: boolean): void;
  resign(v: boolean): void;
}

interface RootData {
  game: { variant: { key: VariantKey } };
  player: { color: Color };
}
interface RootController {
  shogiground: SgApi;
  clock?: ClockController;
  data: RootData;
  offerDraw?: (v: boolean) => void;
  showDrawButton?: () => boolean;
  resign?: (v: boolean, force?: boolean) => void;
  submitUsi?: (v: boolean) => void;
  userJumpPlyDelta?: (plyDelta: Ply) => void;
  redraw: Redraw;
  next?: () => void;
  vote?: (v: boolean) => void;
}
interface Step {
  sfen: Sfen;
  lastSquare: Square | undefined;
}

export function ctrl(root: RootController, step: Step): KeyboardMove {
  let focus = false;
  let handler: KeyboardMoveHandler | undefined;
  let preHandlerBuffer = step;
  const sgState = root.shogiground.state;
  return {
    move(orig, dest, prom) {
      root.shogiground.cancelMoveOrDrop();
      anim(state => userMove(state, orig, dest, prom), root.shogiground.state);
    },
    drop(key, role) {
      // live side from shogiground: the puzzle root's player.color goes stale
      const active = sgState.activeColor;
      const color = active === 'both' ? sgState.turnColor : (active ?? root.data.player.color);
      // kyoto: a flipped drop names the promoted side; shogiground wants the hand role + prom
      const handRole = unpromoteForHand(root.data.game.variant.key)(role) || role;
      root.shogiground.cancelMoveOrDrop();
      anim(
        state => userDrop(state, { role: handRole, color }, key, handRole !== role),
        root.shogiground.state,
      );
    },
    sg: root.shogiground,
    update(step) {
      if (handler)
        handler(
          root.data.game.variant.key,
          step.sfen,
          step.lastSquare,
          root.shogiground.state.activeColor === root.shogiground.state.turnColor,
        );
      else preHandlerBuffer = step;
    },
    registerHandler(h: KeyboardMoveHandler) {
      handler = h;
      if (preHandlerBuffer)
        handler(
          root.data.game.variant.key,
          preHandlerBuffer.sfen,
          preHandlerBuffer.lastSquare,
          root.shogiground.state.activeColor === root.shogiground.state.turnColor,
        );
    },
    hasFocus: () => focus,
    setFocus(v) {
      focus = v;
      root.redraw();
    },
    confirmMove: () => root.submitUsi?.(true),
    jump(plyDelta: number) {
      root.userJumpPlyDelta?.(plyDelta);
      root.redraw();
    },
    clock: () => root.clock,
    draw: () => (root.showDrawButton?.() ? root.offerDraw?.(true) : null),
    resign: v => (root.resign ? root.resign(v, true) : null),
    next: () => root.next?.(),
    vote: (v: boolean) => root.vote?.(v),
  };
}

export function render(ctrl: KeyboardMove): VNode {
  return h('div.keyboard-move', [
    h('input', {
      attrs: {
        spellcheck: 'false',
        autocomplete: 'off',
      },
      hook: onInsert((input: HTMLInputElement) =>
        loadLishogiScript('keyboard-move').then(() => {
          ctrl.registerHandler(
            window.lishogi.modules.keyboardMove!({
              input,
              ctrl,
            }),
          );
        }),
      ),
    }),
    ctrl.hasFocus()
      ? h('em', i18nFormat('pressXtoSubmit', '<enter>'))
      : h('strong', i18nFormat('pressXtoFocus', '<enter>')),
  ]);
}
