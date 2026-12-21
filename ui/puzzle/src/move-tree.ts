import { plyColor } from 'shogi/common';
import { makeNotationWithPosition } from 'shogi/notation';
import { scalashogiCharPair } from 'shogiops/compat';
import type { Position } from 'shogiops/position/position';
import { initialSfen, makeSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop } from 'shogiops/types';
import { makeUsi, parseUsi, toColor } from 'shogiops/util';
import type { TreeWrapper } from 'tree';

export function usiToTree(usis: Usi[]): Tree.Node {
  let pos = parseSfen('standard', initialSfen('standard'), false).unwrap();
  const root: Tree.Node = {
    ply: 0,
    id: '',
    sfen: initialSfen('standard'),
    children: [],
  } as Tree.Node;
  let current = root;
  usis.forEach((usi, i) => {
    const move = parseUsi(usi)!;
    const captured = pos.board.hasPieceAt(move.to);
    const notationMove = makeNotationWithPosition(pos, move, pos.lastMoveOrDrop);
    pos = pos.play(move);
    const nextNode = makeNode(pos, move, notationMove, captured, i + 1);
    current.children.push(nextNode);
    current = nextNode;
  });
  return root;
}

export function sfenToTree(sfen: string): Tree.Node {
  const color = toColor(sfen.split(' ')[1] || 'b');
  const startPly = (Number.parseInt(sfen.split(' ')[3]) || 1) - 1;
  const offset = plyColor(startPly) !== color ? 1 : 0;

  return {
    ply: startPly + offset,
    id: '',
    sfen: sfen,
    check: parseSfen('standard', sfen, false).unwrap().isCheck(),
    children: [],
  } as Tree.Node;
}

export function mergeSolution(
  root: TreeWrapper,
  initialPath: Tree.Path,
  solution: Usi[],
  pov: Color,
): void {
  const initialNode = root.nodeAtPath(initialPath);
  let pos = parseSfen('standard', initialNode.sfen, false).unwrap();
  const fromPly = initialNode.ply;

  const nodes = solution.map((usi, i) => {
    const move = parseUsi(usi)!;
    const captured = pos.board.hasPieceAt(move.to);
    const notationMove = makeNotationWithPosition(pos, move, pos.lastMoveOrDrop);
    pos = pos.play(move);
    const node = makeNode(pos, move, notationMove, captured, fromPly + i + 1);
    if ((pov == 'sente') == (node.ply % 2 == 1)) (node as any).puzzle = 'good';
    return node;
  });
  root.addNodes(nodes, initialPath);
}

const makeNode = (
  pos: Position,
  md: MoveOrDrop,
  notation: MoveNotation,
  capture: boolean,
  ply: number,
): Tree.Node => ({
  ply,
  sfen: makeSfen(pos),
  id: scalashogiCharPair(md, 'standard'),
  usi: makeUsi(md),
  notation: notation,
  capture: capture,
  check: pos.isCheck(),
  children: [],
});
