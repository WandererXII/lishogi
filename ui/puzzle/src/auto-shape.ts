import { moveAnnotation } from 'ceval/move-annotation';
import type { PracticeCtrl } from 'ceval/practice';
import type { CevalCtrl } from 'ceval/types';
import * as winningChances from 'ceval/winning-chances';
import type { Api as SgApi } from 'shogiground/api';
import type { DrawShape } from 'shogiground/draw';
import { opposite } from 'shogiground/util';
import { isDrop, makeSquareName, parseUsi } from 'shogiops/util';
import type { Vm } from './interfaces';

interface Opts {
  vm: Vm;
  ceval: CevalCtrl;
  practice?: PracticeCtrl;
  ground: SgApi;
  threatMode: boolean;
}

function makeAutoShapesFromUsi(
  usi: Usi,
  color: Color,
  brush: 'engine' | 'engineAlt' | 'engineThreat' | 'engineThreatAlt',
): DrawShape[] {
  const move = parseUsi(usi);
  if (!move) return [];
  if (isDrop(move))
    return [
      {
        orig: { color, role: move.role },
        dest: makeSquareName(move.to),
        brush: brush,
      },
    ];
  else {
    return [
      {
        orig: makeSquareName(move.from),
        dest: makeSquareName(move.to),
        brush: brush,
        description: move.promotion ? '+' : undefined,
      },
    ];
  }
}

export default function (opts: Opts): DrawShape[] {
  if (opts.practice) return opts.practice.shapes();
  const n = opts.vm.node;
  const hovering = opts.ceval.hovering();
  const color = opts.ground.state.activeColor;
  const turnColor = opts.ground.state.turnColor;
  let shapes: DrawShape[] = [];
  if (hovering && hovering.sfen === n.sfen)
    shapes = shapes.concat(makeAutoShapesFromUsi(hovering.usi, turnColor, 'engine'));
  if (opts.ceval.showAutoShapes() && opts.vm.showComputer()) {
    if (!hovering && Number(opts.ceval.multiPv())) {
      const nextBest = opts.ceval.enabled() && n.ceval ? n.ceval.pvs[0].moves[0] : undefined;
      if (nextBest) shapes = shapes.concat(makeAutoShapesFromUsi(nextBest, turnColor, 'engine'));
      if (opts.ceval.enabled() && n.ceval?.pvs?.[1] && !(opts.threatMode && n.threat?.pvs[2])) {
        n.ceval.pvs.forEach((pv, i) => {
          if (pv.moves[0] === nextBest) return;
          const shift = winningChances.povDiff(color as Color, n.ceval!.pvs[0], pv);
          if (shift > 0.2 || isNaN(shift) || shift < 0) return;
          shapes = shapes.concat(
            makeAutoShapesFromUsi(pv.moves[0], turnColor, i > 0 ? 'engineAlt' : 'engine'),
          );
        });
      }
    }
  }
  if (opts.ceval.enabled() && opts.threatMode && n.threat) {
    const threatColor = opposite(turnColor);
    const [pv0, ...pv1s] = n.threat.pvs;
    shapes = shapes.concat(makeAutoShapesFromUsi(pv0.moves[0], threatColor, 'engineThreat'));
    pv1s.forEach(pv => {
      const shift = winningChances.povDiff(threatColor, pv0, pv);
      if (shift > 0.2 || isNaN(shift) || shift < 0) return;
      shapes = shapes.concat(makeAutoShapesFromUsi(pv.moves[0], threatColor, 'engineThreatAlt'));
    });
  }
  if (opts.ceval.showMoveAnnotation() && opts.vm.showComputer()) shapes.push(...moveAnnotation(n));
  return shapes;
}
