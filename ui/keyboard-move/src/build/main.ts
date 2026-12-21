import type { DrawShape } from 'shogiground/draw';
import { Board } from 'shogiops/board';
import type { Position } from 'shogiops/position/position';
import { unpromoteForHand } from 'shogiops/position/util';
import { parseSfen } from 'shogiops/sfen';
import { SquareSet } from 'shogiops/square-set';
import type { Color, Role, Square } from 'shogiops/types';
import { isDrop, makeSquareName, opposite } from 'shogiops/util';
import type { KeyboardMove, KeyboardMoveHandler } from '../ctrl';
import {
  allCandidates,
  allRolesR,
  KKlastDestR,
  keyR,
  regexMatchAllSquares,
  toMoveOrDrop,
  toRole,
} from '../util';

// NO chushogi support, because of - lion moves and three character long coords

// possible coordinates: 1一; 1a; 11 - all start with number
// full-width or half-width digit - '１' == '1'
// ignore case - 1A == 1a; P-7f == p-7F
//
// Promote unless speficied otherwise (= or 不成)
// Support last dest for 同 or for 銀x

// bb3 b3b
// b32 32b

interface Opts {
  input: HTMLInputElement;
  ctrl: KeyboardMove;
}

interface SubmitOpts {
  submitCommand: boolean;
}
type Submit = (v: string, submitOpts: SubmitOpts) => void;

function main(opts: Opts): KeyboardMoveHandler | undefined {
  if (opts.input.classList.contains('ready')) return;
  opts.input.classList.add('ready');
  let pos: Position | null = null;
  let lastKey: Key | null | undefined;
  let canPlay: boolean | undefined;
  let drewHints = false; // only clear auto-shapes we drew - others belong to the host page

  const submit: Submit = (v: string, submitOpts: SubmitOpts) => {
    opts.input.classList.remove('wrong');
    v = v.toLowerCase().replace(/\s/g, '');

    if (v === '' && submitOpts.submitCommand) {
      if (canPlay) opts.ctrl.confirmMove();
      else opts.ctrl.sg.cancelMoveOrDrop();
      return;
    }

    if (lastKey) {
      if (KKlastDestR.test(v)) v = v + lastKey;
      else if (v.includes('同')) v = v.replace('同', lastKey);
    }
    const shapes: DrawShape[] = [];
    const move = pos && toMoveOrDrop(v, pos);

    if (!submitOpts.submitCommand) {
      if (move) {
        if (isDrop(move))
          shapes.push({
            orig: { color: pos!.turn, role: unpromoteForHand(pos!.rules)(move.role) || move.role },
            dest: makeSquareName(move.to),
            brush: `${!canPlay ? 'pre-' : ''}confirm`,
          });
        else
          shapes.push({
            orig: makeSquareName(move.from),
            dest: makeSquareName(move.to),
            brush: `${!canPlay ? 'pre-' : ''}confirm`,
            description: move.promotion ? '+' : undefined,
          });
      } else if (pos) {
        const sqs = regexMatchAllSquares(v);
        // strip the square first - rank letters b/d/g/h are also role letters
        const m = (sqs.length === 1 ? v.replace(keyR, '') : v).match(allRolesR)?.[0] || '';
        const forceDrop = v.includes('*') || v.includes('打');
        const role = toRole(pos.rules, m);
        const brush = `${!canPlay ? 'pre-' : ''}suggest`;

        if (sqs.length === 1) {
          if (role && !forceDrop) {
            for (const sq of allCandidates(sqs[0], role, pos))
              shapes.push({ orig: makeSquareName(sq), dest: makeSquareName(sqs[0]), brush });
          } else shapes.push({ orig: makeSquareName(sqs[0]), dest: makeSquareName(sqs[0]), brush });
        } else if (role && Math.abs(m.length - v.length) <= 1) {
          if (!forceDrop) {
            const pieces = Array.from(pos.board.byPiece(pos.turn, role));
            for (const piece of pieces)
              shapes.push({ orig: makeSquareName(piece), dest: makeSquareName(piece), brush });
          }
          // kyoto: the flipped side of a hand piece is dropped from the hand piece
          const handRole =
            (pos.rules === 'kyotoshogi' && unpromoteForHand(pos.rules)(role)) || role;
          if (pos.hands.color(pos.turn).get(handRole) > 0)
            shapes.push({
              orig: { color: pos.turn, role: handRole },
              dest: { color: pos.turn, role: handRole },
              brush,
            });
        }
      }
      if (!v.length) opts.input.classList.toggle('wrong', false);
    } else {
      if (move) {
        if (isDrop(move)) opts.ctrl.drop(makeSquareName(move.to), move.role);
        else opts.ctrl.move(makeSquareName(move.from), makeSquareName(move.to), !!move.promotion);
        clear();
      } else if (v.length > 1 && 'resign'.startsWith(v)) {
        if (v === 'resign') {
          opts.ctrl.resign(true);
          clear();
        }
      } else if (v.length > 0 && 'clock'.startsWith(v)) {
        if ('clock' === v) {
          readClocks(opts.ctrl.clock());
          clear();
        }
      } else if (v.length > 0 && 'who'.startsWith(v)) {
        if ('who' === v) {
          const { activeColor, orientation } = opts.ctrl.sg.state;
          readOpponentName(activeColor, orientation);
          clear();
        }
      } else if (v.length > 0 && 'draw'.startsWith(v)) {
        if ('draw' === v) {
          opts.ctrl.draw();
          clear();
        }
      } else if (v.length > 0 && 'next'.startsWith(v)) {
        if ('next' === v) {
          opts.ctrl.next?.();
          clear();
        }
      } else if (v.length > 0 && 'upv'.startsWith(v)) {
        if ('upv' === v) {
          opts.ctrl.vote?.(true);
          clear();
        }
      } else if (v.length > 0 && 'downv'.startsWith(v)) {
        if ('downv' === v) {
          opts.ctrl.vote?.(false);
          clear();
        }
      } else {
        const wrong = !!v.length;
        if (wrong && !opts.input.classList.contains('wrong')) window.lishogi.sound.play('error');
        opts.input.classList.toggle('wrong', wrong);
      }
    }
    if (!opts.input.classList.contains('wrong') && (shapes.length || drewHints)) {
      opts.ctrl.sg.setAutoShapes(shapes);
      drewHints = shapes.length > 0;
    }
  };
  const clear = () => {
    opts.input.value = '';
    opts.input.classList.remove('wrong');
  };
  makeBindings(opts, submit, clear);
  return (variant: VariantKey, sfen: Sfen, lastSquare: Square | undefined, yourMove: boolean) => {
    pos = parseSfen(variant, sfen, false).unwrap();
    lastKey = lastSquare !== undefined ? makeSquareName(lastSquare) : undefined;
    canPlay = yourMove;
    // premove/predrop
    if (!canPlay) {
      pos = pos.update({ turn: opposite(pos.turn) });
      const myOccupied = pos.board.byColor(pos.turn);
      const roleMap = new Map<Role, SquareSet>();

      for (const r of pos.board.presentRoles()) {
        roleMap.set(r, pos.board.byRole(r).intersect(myOccupied));
      }

      pos = pos.update({
        board: Board.from(
          myOccupied,
          pos.turn === 'sente' ? myOccupied : SquareSet.empty(),
          pos.turn === 'gote' ? myOccupied : SquareSet.empty(),
          roleMap,
        ),
      });
    }

    submit(opts.input.value, { submitCommand: false });
  };
}

let initiated = false; // so that enter keydown to focus, doesn't trigger keyup to submit
// IME: the Enter confirming a conversion has a composing keydown (isComposing/229), plain keyup
const isComposing = (e: KeyboardEvent) => e.isComposing || e.keyCode === 229;
function makeBindings(opts: any, submit: Submit, clear: () => void) {
  let composing = false; // last keydown was part of an IME composition
  window.lishogi.mousetrap.bind('enter', (e: KeyboardEvent) => {
    // a focused button or link keeps its Enter
    if (!(e.target as Element).closest('a, button, summary, [role="button"]')) opts.input.focus();
  });
  opts.input.addEventListener('keyup', (e: KeyboardEvent) => {
    if (!e.isTrusted) return;
    const v = (e.target as HTMLInputElement).value;
    const submitCommand = e.which === 13 && initiated && !composing && !isComposing(e);

    if (v.includes('/')) {
      focusChat();
      clear();
    } else submit(v, { submitCommand });
  });
  opts.input.addEventListener('focus', () => opts.ctrl.setFocus(true));
  opts.input.addEventListener('blur', () => {
    opts.ctrl.setFocus(false);
    initiated = false;
  });
  // prevent default on arrow keys: they only replay moves
  opts.input.addEventListener('keydown', (e: KeyboardEvent) => {
    initiated = true;
    composing = isComposing(e);
    if (!composing && e.which > 36 && e.which < 41) {
      if (e.which === 37) opts.ctrl.jump(-1);
      else if (e.which === 38) opts.ctrl.jump(-999);
      else if (e.which === 39) opts.ctrl.jump(1);
      else opts.ctrl.jump(999);
      e.preventDefault();
    }
  });
}

function focusChat() {
  const chatInput = document.querySelector('.mchat .mchat__say') as HTMLInputElement;
  if (chatInput) chatInput.focus();
}

function readClocks(clockCtrl: any | undefined) {
  if (!clockCtrl) return;
  const msgs = ['sente', 'gote'].map(color => {
    const time = clockCtrl.millisOf(color);
    const date = new Date(time);
    const msg = `${time >= 3600000 ? simplePlural(Math.floor(time / 3600000), 'hour') : ''} ${simplePlural(date.getUTCMinutes(), 'minute')} ${simplePlural(date.getUTCSeconds(), 'second')}`;
    return `${color}: ${msg}`;
  });
  window.lishogi.sound.say({ en: msgs.join('. ') });
}

function readOpponentName(activeColor: Color | 'both' | undefined, orientation: Color): void {
  // a player sees the opponent on top unless the board is flipped
  const flipped =
    (activeColor === 'sente' || activeColor === 'gote') && orientation !== activeColor;
  const name = document.querySelector(`.ruser-${flipped ? 'bottom' : 'top'} .name`)?.textContent;
  if (name) window.lishogi.sound.say({ en: name });
}

function simplePlural(nb: number, word: string) {
  return `${nb} ${word}${nb != 1 ? 's' : ''}`;
}

window.lishogi.registerModule(__bundlename__, main);
