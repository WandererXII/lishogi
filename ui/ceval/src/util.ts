import { useJapanese } from 'common/common';
import type { Position } from 'shogiops/position/position';
import { opposite } from 'shogiops/util';

export function isEvalBetter(a: Tree.ClientEval, b: Tree.ClientEval): boolean {
  return a.depth > b.depth || (a.depth === b.depth && a.nodes > b.nodes);
}

export const confirmEngineReload = (): boolean =>
  confirm(
    useJapanese()
      ? 'エンジンを変更するとページが再読み込みされ、保存されていない手や注釈は失われます。'
      : 'Changing the engine reloads the page. Unsaved moves and annotations will be lost.',
  );

export const unsupportedVariants: VariantKey[] = ['chushogi', 'annanshogi'];

export function invalidPosition(pos: Position): boolean {
  if (pos.rules === 'dobutsu') {
    // Fail - if we are in check and all moves lead to check
    if (pos.isCheck()) {
      const allMoves = pos.allMoveDests();
      if (
        [...allMoves.entries()].every(([orig, dests]) => {
          return [...dests].every(dest => {
            let nextPos = pos.play({ from: orig, to: dest });
            nextPos = nextPos.update({ turn: opposite(nextPos.turn) });
            return nextPos.isCheck();
          });
        })
      )
        return true;
    }

    // Fail - if opposite check
    const oppositePos = pos.update({ turn: opposite(pos.turn) });

    if (oppositePos.isCheck()) return true;

    return false;
  } else return false;
}
