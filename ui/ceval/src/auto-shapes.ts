import { sfenColor } from 'shogi/common';
import type { DrawShape } from 'shogiground/draw';
import { opposite } from 'shogiground/util';
import { isDrop, makeSquareName, parseUsi } from 'shogiops/util';
import { moveAnnotation } from './move-annotation';
import type { CevalCtrl } from './types';
import * as winningChances from './winning-chances';

export function makeShapesFromUsi(
  color: Color,
  usi: Usi,
  brush: 'engine' | 'engineAlt' | 'engineThreat' | 'engineThreatAlt',
): DrawShape[] {
  const move = parseUsi(usi)!;
  const dest = makeSquareName(move.to);
  if (isDrop(move)) return [{ orig: { color, role: move.role }, dest, brush }];
  return [
    {
      orig: makeSquareName(move.from),
      dest,
      description: move.promotion ? '+' : undefined,
      brush,
    },
  ];
}

export function cevalShapes(ceval: CevalCtrl): DrawShape[] {
  const { opts } = ceval;
  const node = opts.getNode();
  const color = sfenColor(node.sfen);
  const rcolor = opposite(color);
  const hovering = ceval.hovering();
  const { eval: nEval, sfen: nSfen, ceval: nCeval, threat: nThreat } = node;

  let shapes: DrawShape[] = [];
  if (hovering && hovering.sfen === nSfen)
    shapes = shapes.concat(makeShapesFromUsi(color, hovering.usi, 'engine'));
  if (ceval.showAutoShapes() && opts.showComputer()) {
    if (nEval?.best) shapes = shapes.concat(makeShapesFromUsi(rcolor, nEval.best, 'engine'));
    if (!hovering && Number.parseInt(ceval.multiPv())) {
      const curNodeBest = ceval.enabled() && nCeval;
      const nextBest = curNodeBest ? nCeval.pvs[0].moves[0] : opts.nextNodeBest();
      if (nextBest)
        shapes = shapes.concat(
          makeShapesFromUsi(color, nextBest, curNodeBest ? 'engine' : 'engineThreat'),
        );
      if (
        ceval.enabled() &&
        nCeval?.pvs[1] &&
        !(opts.threatMode() && nThreat && nThreat.pvs.length > 2)
      ) {
        nCeval.pvs.forEach((pv, i) => {
          if (pv.moves[0] === nextBest) return;
          const shift = winningChances.povDiff(color, nCeval.pvs[0], pv);
          if (shift >= 0 && shift < 0.2) {
            shapes = shapes.concat(
              makeShapesFromUsi(color, pv.moves[0], i > 0 ? 'engineAlt' : 'engine'),
            );
          }
        });
      }
    }
  }
  if (ceval.enabled() && opts.threatMode() && nThreat && opts.showComputer()) {
    const [pv0, ...pv1s] = nThreat.pvs;

    shapes = shapes.concat(makeShapesFromUsi(rcolor, pv0.moves[0], 'engineThreat'));

    pv1s.forEach(pv => {
      const shift = winningChances.povDiff(rcolor, pv0, pv);
      if (shift >= 0 && shift < 0.2) {
        shapes = shapes.concat(makeShapesFromUsi(rcolor, pv.moves[0], 'engineThreatAlt'));
      }
    });
  }
  if (ceval.showMoveAnnotation() && opts.showComputer()) shapes.push(...moveAnnotation(node));
  return shapes;
}
