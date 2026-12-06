import { plyColor } from 'shogi/common';
import { opposite } from 'shogiground/util';
import type { Shogi } from 'shogiops/position/rules/shogi';
import { pieceForcePromote } from 'shogiops/position/util';
import { parseSfen } from 'shogiops/sfen';
import type { Result } from 'shogiops/types';
import { isDrop, isMove, parseUsi } from 'shogiops/util';
import { path as pathOps } from 'tree';
import type { MoveTest, Puzzle, Vm } from './interfaces';

type MoveTestReturn = undefined | 'fail' | 'win' | MoveTest;

// checks whether both usi actually aren't the same, although it doesn't look like it at first
// for example - 1i1a+ === 1i1a if promotion is forced anyways
// `before` is the position before u1 is played
function sameMove(u1: string, u2: string, before: Shogi): boolean {
  const usi1 = parseUsi(u1)!;
  const usi2 = parseUsi(u2)!;
  if (isDrop(usi1) && isDrop(usi2)) {
    return usi1.role === usi2.role && usi1.to === usi2.to;
  } else if (isMove(usi1) && isMove(usi2)) {
    const role = before.board.roleAt(usi1.from);
    return (
      usi1.from === usi2.from &&
      usi1.to === usi2.to &&
      (!!usi1.promotion === !!usi2.promotion ||
        (!!role && pieceForcePromote('standard')({ role: role, color: before.turn }, usi1.to)))
    );
  }
  return false;
}

export default function moveTest(vm: Vm, puzzle: Puzzle): MoveTestReturn {
  if (vm.mode === 'view') return;
  if (!pathOps.contains(vm.path, vm.initialPath)) return;

  const playedByColor = opposite(plyColor(vm.node.ply));
  if (playedByColor !== vm.pov) return;

  const start = pathOps.size(vm.initialPath);
  const nodes = vm.nodeList.slice(start + 1);

  for (const i in nodes) {
    const shogi = parseSfen('standard', nodes[i].sfen, false).unwrap() as Shogi;
    const outcome = shogi.outcome()?.result;
    const winOutcomes: Result[] = ['checkmate', 'stalemate'];
    if (outcome && winOutcomes.includes(outcome)) {
      vm.node.puzzle = 'win';
      return vm.node.puzzle;
    }
    const usi = nodes[i].usi!;
    const solUsi = puzzle.solution[i];
    const before = parseSfen(
      'standard',
      vm.nodeList[start + Number(i)].sfen,
      false,
    ).unwrap() as Shogi;
    if (!sameMove(usi, solUsi, before)) {
      vm.node.puzzle = 'fail';
      return vm.node.puzzle;
    }
  }

  const nextUsi = puzzle.solution[nodes.length];
  if (!nextUsi) {
    vm.node.puzzle = 'win';
    return vm.node.puzzle;
  }

  // from here we have a next move
  vm.node.puzzle = 'good';

  return {
    move: parseUsi(nextUsi)!,
    sfen: vm.node.sfen,
    path: vm.path,
  };
}
