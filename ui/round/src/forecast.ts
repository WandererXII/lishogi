import * as game from 'game';
import { started } from 'game/status';
import { i18n } from 'i18n';
import type { State } from 'shogiground/state';
import type * as sg from 'shogiground/types';
import { eventPosition, getHandPieceAtDomPos, getKeyAtDomPos } from 'shogiground/util';
import { ops as treeOps, path as treePath } from 'tree';
import type RoundController from './ctrl';
import type { ForecastStep } from './interfaces';
import * as round from './round';
import * as xhr from './xhr';

type Line = Tree.Node[];

// - live: the game is where it was when the user started
// - answer: the opponent played into the line on the board, it's the user's turn
// - stale: the game went somewhere else
type Phase = 'live' | 'answer' | 'stale';

// the server doesn't keep more moves
const maxLineLength = 30;

function contains(l1: Line, l2: Line): boolean {
  return l1.length >= l2.length && l2.every((n, i) => n.id === l1[i].id);
}

// different answers to the same moves
function collides(l1: Line, l2: Line): boolean {
  const i = l1.findIndex((n, i) => n.id !== l2[i]?.id);
  return i % 2 === 1 && i < l2.length;
}

function truncate(line: Line): Line {
  const length = Math.min(line.length, maxLineLength);
  return line.slice(0, length - (length % 2));
}

const toSteps = (line: Line): ForecastStep[] =>
  line.map(({ ply, usi, sfen, check }) => ({ ply, usi: usi!, sfen, check }));

const copy = (node: Tree.Node): Tree.Node => ({
  ...node,
  children: [],
  forceVariation: undefined,
});

/* Conditional premoves in correspondence games.
 * They are variations that branch off the last move of the game,
 * and start when the user moves a piece of the opponent.
 */
export default class ForecastController {
  loading = false;
  private lines: Line[] = [];
  private saved: Set<Tree.Path> = new Set();
  // where the game was when the user left it, undefined unless making premoves
  private base: Tree.Path | undefined;

  constructor(readonly ctrl: RoundController) {}

  get active(): boolean {
    return this.base !== undefined;
  }

  enabled = (): boolean => {
    const d = this.ctrl.data;
    return (
      !this.ctrl.nvui &&
      game.isPlayerPlaying(d) &&
      game.conditionallyPremovable(d) &&
      !game.hasAi(d) &&
      !!d.player.user &&
      started(d)
    );
  };

  private waiting = (): boolean => this.enabled() && !game.isPlayerTurn(this.ctrl.data);

  // at the current position of the game, moving a piece of the opponent starts premoving
  canStart = (): boolean =>
    !this.active && this.waiting() && this.ctrl.path === this.ctrl.gamePath();

  // the next move on the board is one the user makes for the opponent
  movesOpponent = (): boolean => {
    const turnColor = this.ctrl.node.ply % 2 === 0 ? 'sente' : 'gote';
    return (this.active || this.canStart()) && turnColor !== this.ctrl.data.player.color;
  };

  phase = (): Phase | undefined => {
    if (this.base === undefined) return;
    const end = this.ctrl.gamePath();
    if (end === this.base) return 'live';
    const played = this.advanced(end) && treePath.contains(this.ctrl.path, end);
    return played && this.enabled() && !this.waiting() ? 'answer' : 'stale';
  };

  gameAdvanced = (): boolean => this.advanced(this.ctrl.gamePath());

  private advanced = (end: Tree.Path): boolean =>
    this.base !== undefined && end !== this.base && treePath.contains(end, this.base);

  // moves on the board after the current position of the game
  private currentLine = (): Line => {
    const { path, gamePath } = this.ctrl;
    return treePath.contains(path, gamePath()) ? this.lineTo(path) : [];
  };

  hasVariations = (): boolean => !!this.ctrl.lastNode().children.length;

  isUnsaved = (path: Tree.Path): boolean => {
    if (this.ctrl.variations.enabled()) return false;
    const end = this.ctrl.gamePath();
    return path !== end && treePath.contains(path, end) && !this.saved.has(path);
  };

  isSaved = (path: Tree.Path): boolean => this.saved.has(path);

  canSave = (): boolean => {
    const line = truncate(this.currentLine());
    return this.phase() === 'live' && line.length > 1 && !this.lines.some(l => contains(l, line));
  };

  // called when the user moves around in the tree
  onJump = (): void => {
    if (this.ctrl.variations.enabled()) return;
    const { path } = this.ctrl;
    const end = this.ctrl.gamePath();
    const was = this.base;
    if (path !== end && treePath.contains(path, end)) {
      if (was === undefined || (this.waiting() && this.advanced(end))) this.base = end;
    } else if (treePath.contains(end, path) && !(path === end && this.phase() === 'answer')) {
      this.base = undefined;
      if (was !== undefined && was !== end) this.rebuild();
    }
  };

  leave = (): void => {
    this.base = undefined;
    this.rebuild();
    this.ctrl.userJump(this.ctrl.gamePath(), true);
  };

  play = (usi: Usi): void => {
    const { ctrl } = this;
    const node = this.phase() !== 'stale' && round.nextNode(ctrl.data, ctrl.node, usi);
    if (node) {
      const path = ctrl.tree.addNode(node, ctrl.path)!;
      markVariations(ctrl.lastNode());
      ctrl.jump(path, false);
    } else ctrl.jump(ctrl.path);
    ctrl.redraw();
  };

  save = (): void => {
    if (!this.canSave() || this.loading) return;
    const line = truncate(this.currentLine());
    this.store([...this.lines.filter(l => !contains(line, l) && !collides(line, l)), line]);
  };

  // keeps the moves before the path
  removeFrom = (path: Tree.Path): void => {
    if (this.loading) return;
    const { ctrl } = this;
    const saved = this.isSaved(path);
    const line = this.lineTo(path);
    const lines = this.lines.filter(l => !contains(l, line));
    const before = truncate(line.slice(0, -1));
    if (before.length && !lines.some(l => contains(l, before))) lines.push(before);

    if (treePath.contains(ctrl.path, path)) ctrl.userJump(treePath.init(path), true);
    if (saved) this.store(lines);
    else {
      ctrl.tree.deleteNodeAt(path);
      ctrl.restoreLocalGlyphs();
      markVariations(ctrl.lastNode());
    }
  };

  private lineTo = (path: Tree.Path): Line =>
    this.ctrl.tree.getNodeList(path).slice(treePath.size(this.ctrl.gamePath()) + 1);

  private store = (lines: Line[]): void => {
    const { data, redraw, socket } = this.ctrl;
    const previous = this.lines;
    const { plies } = data.game;
    const unchanged = () => this.ctrl.data.game.plies === plies;
    this.replaceLines(lines);
    this.loading = true;
    redraw();
    xhr
      .saveForecasts(data.game.id, lines.map(toSteps))
      .then(
        res => {
          this.loading = false;
          // the game moved on before the lines got there
          if (res.reload) socket.reload({});
          else if (unchanged()) this.replaceLines(this.parse(res.steps));
        },
        () => {
          this.loading = false;
          if (unchanged()) this.replaceLines(previous);
          else socket.reload({});
          window.lishogi.announce({ msg: i18n('failedToSavePremoves') });
        },
      )
      .then(redraw);
  };

  // the user's move on the board, once the opponent played into the line
  answer = (): Line => (this.phase() === 'answer' ? this.currentLine() : []);

  playAnswer = (): void => {
    const [node, ...rest] = this.answer();
    if (!node || this.loading) return;
    const { data, redraw, socket } = this.ctrl;
    const line = truncate(rest);
    // onGameMove drops the move from the line once it's played
    this.lines = [[node, ...line]];
    this.loading = true;
    redraw();
    xhr
      .playAndSaveForecasts(data.game.id, node.usi!, line.length ? [toSteps(line)] : [])
      .catch(() => socket.reload({}))
      .then(() => {
        this.loading = false;
        redraw();
      });
  };

  // the game went on, but the board stays as it is while the user is premoving
  onGameMove = (node: Tree.Node): void => {
    this.lines = this.lines
      .filter(line => line[0].id === node.id)
      .map(line => line.slice(1))
      .filter(line => line.length);
    this.rebuild();
    this.catchUp();
  };

  load = (kept: Tree.Node[] = []): void => {
    this.lines = this.parse(this.ctrl.data.forecast);
    this.rebuild(kept);
    this.catchUp();
  };

  clear = (): void => {
    this.base = undefined;
    this.lines = [];
    this.rebuild();
  };

  private catchUp = (): void => {
    const end = this.ctrl.gamePath();
    const { path } = this.ctrl;
    if (this.waiting() && this.advanced(end) && treePath.contains(path, end))
      this.base = path === end ? undefined : end;
  };

  private parse = (steps: ForecastStep[][] | undefined): Line[] => {
    const last = this.ctrl.lastNode();
    return (steps || []).flatMap(line => {
      const nodes: Line = [];
      for (const { usi } of line) {
        const node = round.nextNode(this.ctrl.data, nodes[nodes.length - 1] || last, usi);
        if (!node) return [];
        nodes.push(node);
      }
      return nodes.length ? [nodes] : [];
    });
  };

  private setLines = (lines: Line[]): void => {
    const end = this.ctrl.gamePath();
    this.lines = lines;
    this.saved = new Set();
    for (const line of lines) {
      this.ctrl.tree.addNodes(line.map(copy), end);
      let path = end;
      for (const node of line) {
        path += node.id;
        this.saved.add(path);
      }
    }
    markVariations(this.ctrl.lastNode());
  };

  private replaceLines = (lines: Line[]): void => {
    this.lines = lines;
    this.rebuild();
    this.ctrl.setPath(this.ctrl.path);
  };

  // leaves the game, the saved lines and, while premoving, the line on the board
  private rebuild = (kept: Tree.Node[] = this.ctrl.tree.getNodeList(this.ctrl.path)): void => {
    const { tree, mainline } = this.ctrl;
    mainline.forEach((node, i) => {
      node.children = mainline.slice(i + 1, i + 2);
    });
    this.setLines(this.lines);
    if (this.active) tree.addNodes(kept.slice(1).map(copy), treePath.root);
    this.ctrl.restoreLocalGlyphs();
    markVariations(this.ctrl.lastNode());
  };
}

/* Own pieces make a regular premove, the ones of the opponent start conditional premoves,
 * so the active color has to be set before shogiground handles the event.
 */
export function bindPieceChoice(el: HTMLElement, ctrl: RoundController): void {
  const onSelect = (e: Event) => {
    if (!ctrl.forecast.canStart() || ctrl.lionFirstMove) return;
    const { state } = ctrl.shogiground;
    // choosing a promotion or drawing shapes
    if (state.promotion.current || (e instanceof MouseEvent && (e.button !== 0 || e.shiftKey)))
      return;
    const target = pointedAt(ctrl, e);
    const key = typeof target === 'string' ? target : undefined;
    const piece = typeof target === 'string' ? state.pieces.get(target) : target;
    if (piece && piece.color !== state.activeColor && !(key && canCapture(state, key)))
      state.activeColor = piece.color;
  };
  for (const ev of ['mousedown', 'touchstart'])
    el.addEventListener(ev, onSelect, { capture: true, passive: true });
}

function pointedAt(ctrl: RoundController, e: Event): Key | sg.Piece | undefined {
  ctrl.shogiground.refreshBounds();
  const { dom, orientation, dimensions, hands } = ctrl.shogiground.state;
  const pos = eventPosition(e as sg.MouchEvent);
  const bounds = dom.bounds.board.bounds();
  return (
    pos &&
    ((bounds && getKeyAtDomPos(pos, orientation === 'sente', dimensions, bounds)) ||
      getHandPieceAtDomPos(pos, hands.roles, dom.bounds.hands.pieceBounds()))
  );
}

function canCapture({ selected, ...s }: State, key: Key): boolean {
  // a predrop can wait for the piece to move away
  if (!selected) return !!s.selectedPiece && s.activeColor !== s.turnColor;
  if (s.activeColor === s.turnColor) return !!s.movable.dests?.get(selected)?.includes(key);
  return s.premovable.enabled && !!s.premovable.generate?.(selected, s.pieces).includes(key);
}

// else the first one would be taken for a move of the game
export function markVariations(lastNode: Tree.Node): void {
  const first = lastNode.children[0];
  if (first) first.forceVariation = true;
}

export const gameNodes = (root: Tree.Node): Tree.Node[] =>
  treeOps.collect(root, ({ children: [next] }) => (next?.forceVariation ? undefined : next));
