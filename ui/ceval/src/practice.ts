import { defined, type Prop, prop, requestIdleCallbackWithFallback } from 'common/common';
import { plyColor } from 'shogi/common';
import type { DrawShape } from 'shogiground/draw';
import type { Outcome } from 'shogiops/types';
import { isDrop, makeSquareName, parseUsi } from 'shogiops/util';
import { makeShapesFromUsi } from './auto-shapes';
import type { Eval } from './types';
import * as winningChances from './winning-chances';

type Verdict = 'goodMove' | 'inaccuracy' | 'mistake' | 'blunder';

export interface Comment {
  prev: Tree.Node;
  prevPath: Tree.Path;
  verdict: Verdict;
  best?: Usi;
}

interface Hinting {
  mode: 'move' | 'piece';
  usi: Usi;
}

export interface PracticeOpts {
  getVariant(): VariantKey;
  isHandicap(): boolean;
  getNodeList(): Tree.Node[]; // from the root to the current node
  getColor(): Color; // the side the user plays
  outcome(node: Tree.Node): Outcome | undefined;
  ensureCevalRunning(): void;
  playUsi(usi: Usi): void;
  jump(path: Tree.Path): void;
  setAutoShapes(): void;
  redraw(): void;
}

export interface PracticeCtrl {
  readonly opts: PracticeOpts;
  onCeval(): void;
  onJump(): void;
  isMyTurn(): boolean;
  comment: Prop<Comment | null>;
  running: Prop<boolean>;
  hinting: Prop<Hinting | null>;
  resume(): void;
  playableDepth: number;
  preUserJump(from: Tree.Path, to: Tree.Path): void;
  postUserJump(from: Tree.Path, to: Tree.Path): void;
  onUserMove(): void;
  playCommentBest(): void;
  commentShape(enable: boolean): void;
  hint(): void;
  currentNode(): Tree.Node;
  end(): Outcome | undefined;
  shapes(): DrawShape[];
  destroy(): void;
}

const playableDepth = 16;

function detectFourfold(nodeList: Tree.Node[]): void {
  const node = nodeList[nodeList.length - 1];
  if (defined(node.fourfold)) return;
  const position = (n: Tree.Node) => n.sfen.split(' ').slice(0, 3).join(' ');
  const current = position(node);
  node.fourfold = nodeList.filter(n => position(n) === current).length > 3;
}

export function makePractice(opts: PracticeOpts): PracticeCtrl {
  const running = prop(true);
  const comment = prop<Comment | null>(null);
  const hovering = prop<Usi | null>(null);
  const hinting = prop<Hinting | null>(null);
  const played = prop(false);
  let destroyed = false;

  function currentNode(): Tree.Node {
    const nodes = opts.getNodeList();
    return nodes[nodes.length - 1];
  }

  function end(): Outcome | undefined {
    const node = currentNode();
    return node.fourfold ? { result: 'draw', winner: undefined } : opts.outcome(node);
  }

  function commentable(node: Tree.Node | undefined, bonus = 0): node is Tree.Node {
    if (!node) return false;
    if (opts.outcome(node)) return true;
    const ceval = node.ceval;
    return ceval
      ? ceval.depth + bonus >= 15 || (ceval.depth >= 13 && !ceval.cloud && ceval.millis > 3000)
      : false;
  }

  function playable(node: Tree.Node): boolean {
    const ceval = node.ceval;
    return ceval
      ? ceval.depth >= Math.min(ceval.maxDepth || 99, playableDepth) ||
          (ceval.depth >= 15 && (ceval.cloud || ceval.millis > 5000))
      : false;
  }

  function nodeBestUsi(node: Tree.Node): Usi | undefined {
    return node.ceval?.pvs[0].moves[0];
  }

  // `before` is an earlier position to compare with, `prev` the one the move was played in
  function makeComment(before: Tree.Node, node: Tree.Node, best?: Usi): Comment {
    let verdict: Verdict;
    const outcome = opts.outcome(node);

    if (outcome?.winner) verdict = 'goodMove';
    else {
      const nodeEval: Eval =
        node.fourfold || (outcome && !outcome.winner) ? { cp: 0 } : (node.ceval as Eval);
      const shift = -winningChances.povDiff(opts.getColor(), nodeEval, before.ceval!);

      if (best === node.usi) verdict = 'goodMove';
      else if (shift < 0.025) verdict = 'goodMove';
      else if (shift < 0.06) verdict = 'inaccuracy';
      else if (shift < 0.14) verdict = 'mistake';
      else verdict = 'blunder';
    }
    const previous = opts.getNodeList().slice(0, -1);
    return {
      prev: previous[previous.length - 1],
      prevPath: previous.map(n => n.id).join(''),
      verdict,
      best: best !== node.usi && !outcome?.winner ? best : undefined,
    };
  }

  function isMyTurn(): boolean {
    return plyColor(currentNode().ply) === opts.getColor();
  }

  function checkCeval() {
    if (destroyed) return;
    const nodes = opts.getNodeList();
    const node = nodes[nodes.length - 1];
    if (!running()) {
      comment(null);
      return opts.redraw();
    }
    opts.ensureCevalRunning();
    if (isMyTurn()) {
      const h = hinting();
      if (h) {
        h.usi = nodeBestUsi(node) || h.usi;
        opts.setAutoShapes();
      }
    } else {
      comment(null);
      if (node.usi && commentable(node)) {
        const parentNode: Tree.Node | undefined = nodes[nodes.length - 2];
        if (commentable(parentNode, +1))
          comment(makeComment(parentNode, node, nodeBestUsi(parentNode)));
        else {
          /*
           * Looks like the parent node didn't get enough analysis time
           * to be commentable :-/ it can happen if the player premoves
           * or just makes a move before the position is sufficiently analysed.
           * In this case, fall back to comparing to the position before,
           * Since computer moves are supposed to preserve eval anyway.
           * Its best move was for the other side, so there is none to suggest.
           */
          const olderNode: Tree.Node | undefined = nodes[nodes.length - 3];
          if (commentable(olderNode, +1)) comment(makeComment(olderNode, node));
        }
      }
      const best = nodeBestUsi(node);
      if (best && !played() && !end() && playable(node)) {
        // first, the move and a premove answering it can be played synchronously
        played(true);
        opts.playUsi(best);
      } else opts.redraw();
    }
  }

  function resume() {
    running(true);
    checkCeval();
  }

  detectFourfold(opts.getNodeList());
  requestIdleCallbackWithFallback(checkCeval);

  return {
    opts,
    onCeval: checkCeval,
    onJump() {
      played(false);
      hinting(null);
      hovering(null);
      detectFourfold(opts.getNodeList());
      checkCeval();
    },
    isMyTurn,
    comment,
    running,
    hinting,
    resume,
    playableDepth,
    preUserJump(from: Tree.Path, to: Tree.Path) {
      if (from !== to) {
        running(false);
        comment(null);
      }
    },
    postUserJump(from: Tree.Path, to: Tree.Path) {
      if (from !== to && isMyTurn()) resume();
    },
    onUserMove() {
      running(true);
    },
    playCommentBest() {
      const c = comment();
      if (!c) return;
      opts.jump(c.prevPath);
      if (c.best) opts.playUsi(c.best);
    },
    commentShape(enable: boolean) {
      hovering((enable && comment()?.best) || null);
      opts.setAutoShapes();
    },
    hint() {
      const best = nodeBestUsi(currentNode());
      const prev = hinting();
      if (!best || (prev && prev.mode === 'move')) hinting(null);
      else
        hinting({
          mode: prev ? 'move' : 'piece',
          usi: best,
        });
      opts.setAutoShapes();
    },
    currentNode,
    end,
    shapes() {
      const color = plyColor(currentNode().ply);
      const hovered = hovering();
      if (hovered) return makeShapesFromUsi(opts.getColor(), hovered, 'engine');
      const hint = hinting();
      if (!hint) return [];
      if (hint.mode === 'move') return makeShapesFromUsi(color, hint.usi, 'engine');
      const move = parseUsi(hint.usi)!;
      const piece = isDrop(move) ? { color, role: move.role } : makeSquareName(move.from);
      return [{ orig: piece, dest: piece, brush: 'engine' }];
    },
    destroy() {
      destroyed = true;
    },
  };
}
