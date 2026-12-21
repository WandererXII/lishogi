import { loadPieceSpriteByVariant } from 'common/assets';
import { defined, type Prop, prop } from 'common/common';
import { analysis, editor } from 'common/links';
import { promote, roleToForsyth, unpromote } from 'common/shogiops';
import { Shogiground } from 'shogiground';
import type { Api as SgApi } from 'shogiground/api';
import type { NumberPair, Piece } from 'shogiground/types';
import { eventPosition, opposite } from 'shogiground/util';
import { Board } from 'shogiops/board';
import { RULES } from 'shogiops/constants';
import { Hands } from 'shogiops/hands';
import { allRoles, handRoles, promotableRoles, unpromoteForHand } from 'shogiops/position/util';
import {
  forsythToRole,
  initialSfen,
  makeBoardSfen,
  makeHandsSfen,
  makeSfen,
  parseBoardSfen,
  parseHands,
  parseSfen,
} from 'shogiops/sfen';
import type { Role, Rules, Setup, Square } from 'shogiops/types';
import { makeSquareName, parseSquareName, toBW, toColor } from 'shogiops/util';
import type { EditorData, EditorOptions, EditorState, HistoryEntry, Selected } from './interfaces';
import { makeConfig } from './shogiground';

export default class EditorCtrl {
  options: EditorOptions;
  shogiground: SgApi;

  selected: Prop<Selected>;
  initTouchMovePos: NumberPair | undefined;
  lastTouchMovePos: NumberPair | undefined;

  turn!: Color;
  rules: Rules;
  moveNumber!: number;
  // Chu Shogi: where the last move took a lion, only true for the board and turn it was loaded with
  private lionCapture: { square: Square; board: string; turn: Color } | undefined;

  backStack: HistoryEntry[] = [];
  currentBeforeStack: HistoryEntry;
  forwardStack: HistoryEntry[] = [];

  private unbinds: (() => void)[] = [];

  constructor(
    public data: EditorData,
    public redraw: Redraw,
  ) {
    this.rules = this.data.variant;
    this.options = this.data.options || {};

    this.shogiground = Shogiground(makeConfig(this));

    this.selected = prop<Selected>('pointer');

    this.bind();
    if (!this.data.embed) this.bindBrowserHistory();

    this.setShogiground(this.data.sfen);
    this.currentBeforeStack = { rules: this.rules, sfen: this.getSfen() };

    this.updateUrl();
  }

  bind(): void {
    if (!window.lishogi.mousetrap) return;
    const kbd = window.lishogi.mousetrap;
    const preventing = (f: () => void) => {
      const callback = (e: KeyboardEvent) => {
        e.preventDefault();
        f();
      };
      this.unbinds.push(() => kbd.unbind(callback));
      return callback;
    };

    kbd.bind(
      ['f'],
      preventing(() => this.setOrientation(opposite(this.bottomColor()))),
    );
    kbd.bind(
      ['left', 'k', 'mod+z'],
      preventing(() => {
        this.backward();
        this.redraw();
      }),
    );
    kbd.bind(
      ['right', 'j', 'mod+y'],
      preventing(() => {
        this.forward();
        this.redraw();
      }),
    );
    kbd.bind(
      ['up', '0'],
      preventing(() => {
        this.first();
        this.redraw();
      }),
    );
    kbd.bind(
      ['down', '$'],
      preventing(() => {
        this.last();
        this.redraw();
      }),
    );

    const onTouchMove = (e: TouchEvent) => {
      this.lastTouchMovePos = eventPosition(e);
      if (!this.initTouchMovePos) this.initTouchMovePos = this.lastTouchMovePos;
    };
    document.addEventListener('touchmove', onTouchMove);
    this.unbinds.push(() => document.removeEventListener('touchmove', onTouchMove));
  }

  private bindBrowserHistory(): void {
    const onPopState = () => {
      const { rules, sfen, orientation } = this.readEditorUrl();
      const turned = orientation !== this.bottomColor();
      // following an anchor also ends up here
      if (rules === this.rules && sfen === this.getSfen() && !turned) return;

      // not `setOrientation`, it would save the old position under the new address
      if (turned) this.shogiground.toggleOrientation();
      this.setSfen(sfen, rules);
    };
    window.addEventListener('popstate', onPopState);
    this.unbinds.push(() => window.removeEventListener('popstate', onPopState));
  }

  // whoever removes the editor from a page that stays open has to call this
  destroy(): void {
    for (const unbind of this.unbinds) unbind();
    this.shogiground.destroy();
  }

  updateUrl(pushState = false): void {
    if (!this.data.embed) {
      const sfen = this.getSfen();

      if (pushState) window.history.pushState('', '', this.makeEditorUrl(sfen));
      else window.history.replaceState('', '', this.makeEditorUrl(sfen));
    }
  }

  lastClick: { key: Key; time: number } | undefined;
  doubleClickPieceUpdate(key: Key): void {
    if (this.selected() !== 'pointer') return;

    const now = Date.now();
    const doubleClickSpeed = 350;

    if (this.lastClick?.key === key && now - this.lastClick.time < doubleClickSpeed) {
      const piece = this.shogiground.state.pieces.get(key);
      if (piece) {
        const promoted = promote(this.rules)(piece.role as Role);
        if (promoted) piece.role = promoted;
        else {
          const unpromoted = unpromote(this.rules)(piece.role as Role);
          piece.role = unpromoted || piece.role;
          piece.color = opposite(piece.color);
        }

        this.shogiground.state.dom.redraw();
        this.onChange();
      }

      this.lastClick = undefined;
    } else {
      this.lastClick = { key, time: now };
    }
  }

  onChange(history = false, pushState = false): void {
    // shogiground calls back with a delay, the editor may be gone by then
    if (this.shogiground.state.dom.destroyed) return;

    // a click that moved or dropped a piece can't start a double click
    this.lastClick = undefined;

    if (!defined(this.lastLionCapture())) this.lionCapture = undefined;

    const sfen = this.getSfen();

    const before = this.currentBeforeStack;
    // clicking a spare also ends up here, without changing anything
    if (!history && (before.sfen !== sfen || before.rules !== this.rules)) {
      this.forwardStack = [];
      this.backStack.push(before);
      this.currentBeforeStack = { rules: this.rules, sfen };
    }

    this.updateUrl(pushState);

    const cur = this.selected();
    const curPiece =
      typeof cur !== 'string' ? ({ color: cur[0], role: cur[1] } as Piece) : undefined;

    if (curPiece && !this.shogiground.state.selectedPiece)
      this.shogiground.selectPiece(curPiece, true, true);

    this.options.onChange?.(sfen, this.rules, this.bottomColor());

    this.redraw();
  }

  forward(): void {
    if (this.forwardStack.length) {
      const entry = this.forwardStack.pop()!;
      this.backStack.push(this.currentBeforeStack);
      this.currentBeforeStack = entry;
      this.setSfen(entry.sfen, entry.rules, true);
    }
  }

  backward(): void {
    if (this.backStack.length) {
      const entry = this.backStack.pop()!;
      this.forwardStack.push(this.currentBeforeStack);
      this.currentBeforeStack = entry;
      this.setSfen(entry.sfen, entry.rules, true);
    }
  }

  last(): void {
    if (this.forwardStack.length) {
      this.forwardStack.reverse();
      const entry = this.forwardStack.pop()!;
      this.backStack.push(this.currentBeforeStack);
      this.backStack = this.backStack.concat(this.forwardStack);
      this.forwardStack = [];
      this.currentBeforeStack = entry;
      this.setSfen(entry.sfen, entry.rules, true);
    }
  }

  first(): void {
    if (this.backStack.length) {
      this.backStack.reverse();
      const entry = this.backStack.pop()!;
      this.forwardStack.push(this.currentBeforeStack);
      this.forwardStack = this.forwardStack.concat(this.backStack);
      this.backStack = [];
      this.currentBeforeStack = entry;
      this.setSfen(entry.sfen, entry.rules, true);
    }
  }

  private lastLionCapture(): Square | undefined {
    const last = this.lionCapture;
    return last?.turn === this.turn && last.board === this.shogiground.getBoardSfen()
      ? last.square
      : undefined;
  }

  private getSetup(): Setup {
    const board = parseBoardSfen(this.rules, this.shogiground.getBoardSfen()).unwrap(
      b => b,
      _ => Board.empty(),
    );
    const hands = parseHands(this.rules, this.shogiground.getHandsSfen()).unwrap(
      b => b,
      _ => Hands.empty(),
    );
    return {
      board: board,
      hands: hands,
      turn: this.turn,
      moveNumber: this.reasonableMoveNumber(),
      lastLionCapture: this.lastLionCapture(),
    };
  }

  getSfen(setup?: Setup): string {
    if (!defined(setup)) setup = this.getSetup();
    return [
      makeBoardSfen(this.rules, setup.board),
      toBW(setup.turn),
      defined(setup.lastLionCapture)
        ? makeSquareName(setup.lastLionCapture)
        : makeHandsSfen(this.rules, setup.hands),
      setup.moveNumber,
    ].join(' ');
  }

  private getPlayableSfen(): string | undefined {
    return parseSfen(this.rules, this.getSfen(), true).unwrap(
      pos => {
        if (!pos.isEnd()) return makeSfen(pos);
        else return undefined;
      },
      _ => undefined,
    );
  }

  getState(): EditorState {
    return {
      sfen: this.getSfen(),
      playableSfen: this.getPlayableSfen(),
    };
  }

  makeAnalysisUrl(sfen: Sfen, orientation: Color): string {
    return analysis(this.rules, sfen, undefined, orientation);
  }

  makeEditorUrl(sfen: Sfen): string {
    return this.data.baseUrl + editor(this.rules, sfen, this.bottomColor());
  }

  // the opposite of `makeEditorUrl`
  private readEditorUrl(): HistoryEntry & { orientation: Color } {
    const path = window.location.pathname.split('/').slice(2);
    const rules = RULES.find(r => r === path[0]);
    const sfen = path.slice(rules ? 1 : 0).join('/');
    const orientation = new URLSearchParams(window.location.search).get('orientation');
    return {
      rules: rules || 'standard',
      sfen: sfen.replace(/_/g, ' ') || initialSfen(rules || 'standard'),
      orientation: orientation === 'gote' ? 'gote' : 'sente',
    };
  }

  bottomColor(): Color {
    return this.shogiground.state.orientation;
  }

  reasonableMoveNumber(): number {
    return Math.max(1, Math.min(this.moveNumber, 9999));
  }

  setTurn(turn: Color): void {
    this.turn = turn;
    this.onChange();
  }

  startPosition(): void {
    this.setSfen(initialSfen(this.rules));
  }

  clearBoard(): void {
    this.shogiground.selectSquare(null);
    this.shogiground.selectPiece(null);
    this.setSfen(
      this.getSfen({
        board: Board.empty(),
        hands: Hands.empty(),
        turn: this.turn,
        moveNumber: 1,
      }),
    );
  }

  setShogiground(sfen: Sfen, rules: Rules = this.rules): void {
    const splitSfen = sfen.split(' ');
    const newRules = rules !== this.rules;
    const lionCapture = rules === 'chushogi' ? parseSquareName(splitSfen[2] || '') : undefined;
    this.rules = rules;
    this.shogiground.set(
      {
        sfen: { board: splitSfen[0], hands: defined(lionCapture) ? '-' : splitSfen[2] },
        ...(newRules && {
          hands: {
            roles: handRoles(rules),
            inlined: rules !== 'chushogi',
          },
          forsyth: {
            fromForsyth: forsythToRole(rules),
            toForsyth: roleToForsyth(rules),
          },
          promotion: {
            promotesTo: promote(rules),
            unpromotesTo: unpromote(rules),
          },
        }),
      },
      newRules,
    );
    if (newRules) {
      loadPieceSpriteByVariant(rules);
      const tool = this.selected();
      // a spare the new variant doesn't have, `onChange` would select it again
      if (typeof tool !== 'string' && !allRoles(rules).includes(tool[1])) {
        this.selected('pointer');
        this.shogiground.selectPiece(null);
      }
    }
    this.turn = toColor(splitSfen[1]);
    this.lionCapture = defined(lionCapture)
      ? { square: lionCapture, board: this.shogiground.getBoardSfen(), turn: this.turn }
      : undefined;

    this.moveNumber = Number.parseInt(splitSfen[3]) || 1;
  }

  setSfen(sfen: Sfen, rules: Rules = this.rules, history = false): void {
    this.setShogiground(sfen, rules);

    this.onChange(history);
  }

  setHands(hands: Hands): void {
    this.shogiground.set({ sfen: { hands: makeHandsSfen(this.rules, hands) } });
    this.onChange();
  }

  canFillGoteHand(): boolean {
    const setup = this.getSetup();
    const startingBoard = parseSfen(this.rules, initialSfen(this.rules), false).unwrap().board;
    return (
      handRoles(this.rules).every(
        role => this.countPieces(role, setup) <= startingBoard.byRole(role).size(),
      ) &&
      setup.board.occupied.size() + setup.hands.count() <
        startingBoard.occupied.size() - 2 + this.countPieces('king', setup)
    );
  }

  countPieces(role: Role, setup?: Setup): number {
    if (!defined(setup)) setup = this.getSetup();
    // both faces of a Kyoto piece unpromote to each other, only one of them can be in hand
    role = unpromoteForHand(this.rules)(role) || unpromote(this.rules)(role) || role;
    return (
      setup.board.byRole(role).size() +
      (handRoles(this.rules).includes(role)
        ? setup.hands.color('sente').get(role) + setup.hands.color('gote').get(role)
        : 0) +
      (promotableRoles(this.rules).includes(role)
        ? setup.board.byRole(promote(this.rules)(role)!).size()
        : 0)
    );
  }

  fillGotesHand(): void {
    const setup = this.getSetup();
    const startingBoard = parseSfen(this.rules, initialSfen(this.rules)).unwrap().board;
    let goteHand = setup.hands.color('gote');

    for (const role of handRoles(this.rules)) {
      const missing = startingBoard.byRole(role).size() - this.countPieces(role, setup);
      if (missing > 0) goteHand = goteHand.with(role, goteHand.get(role) + missing);
    }

    this.setHands(Hands.from(setup.hands.color('sente'), goteHand));
  }

  setRules(rules: Rules): void {
    this.setShogiground(initialSfen(rules), rules);
    this.onChange(false, true);
  }

  setOrientation(o: Color): void {
    if (this.shogiground.state.orientation !== o) this.shogiground.toggleOrientation();
    // undo entries don't hold the orientation, so a flip isn't one
    this.onChange(true);
  }
}
