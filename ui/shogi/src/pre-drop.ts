import type { Piece, Pieces } from 'shogiground/types';
import { dimensions, fullSquareSet } from 'shogiops/position/util';
import { SquareSet } from 'shogiops/square-set';
import { makeSquareName } from 'shogiops/util';

export function predrop(variant: VariantKey): (piece: Piece, pieces: Pieces) => Key[] {
  return (piece, pieces) => {
    const dims = dimensions(variant);
    const limitDrops = !['kyotoshogi', 'annanshogi', 'dobutsu'].includes(variant);
    let mask = fullSquareSet(variant);
    if ((piece.role === 'pawn' || piece.role === 'lance') && limitDrops)
      mask = mask.diff(SquareSet.fromRank(piece.color === 'sente' ? 0 : dims.ranks - 1));
    else if (piece.role === 'knight' && limitDrops)
      mask = mask.diff(
        piece.color === 'sente' ? SquareSet.ranksAbove(2) : SquareSet.ranksBelow(dims.ranks - 3),
      );
    return Array.from(mask, s => makeSquareName(s)).filter(k => {
      const p = pieces.get(k);
      return !p || p.color !== piece.color;
    });
  };
}
