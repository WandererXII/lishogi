import { moveAnnotation } from 'ceval/move-annotation';
import * as winningChances from 'ceval/winning-chances';
import { sfenColor } from 'shogi/common';
import type { DrawShape } from 'shogiground/draw';
import { opposite } from 'shogiground/util';
import type { Role } from 'shogiops/types';
import { isDrop, makeSquareName, parseUsi } from 'shogiops/util';
import type AnalyseCtrl from './ctrl';

function pieceDrop(
  key: Key,
  role: Role,
  color: Color,
  brush: 'engine' | 'engineAlt' | 'engineThreat' | 'engineThreatAlt',
): DrawShape {
  return {
    orig: { color, role },
    dest: key,
    brush: brush,
  };
}

export function makeShapesFromUsi(
  color: Color,
  usi: Usi,
  brush: 'engine' | 'engineAlt' | 'engineThreat' | 'engineThreatAlt',
): DrawShape[] {
  const move = parseUsi(usi)!;
  const to = makeSquareName(move.to);
  if (isDrop(move)) return [pieceDrop(to, move.role, color, brush)];
  return [
    {
      orig: makeSquareName(move.from),
      dest: to,
      description: move.promotion ? '+' : undefined,
      brush,
    },
  ];
}

export function compute(ctrl: AnalyseCtrl): DrawShape[] {
  const color = sfenColor(ctrl.node.sfen);
  const rcolor = opposite(color);

  if (ctrl.practice) {
    const hover = ctrl.practice.hovering();
    if (hover) return makeShapesFromUsi(color, hover.usi, 'engine');

    const hint = ctrl.practice.hinting();
    if (hint) {
      if (hint.mode === 'move') return makeShapesFromUsi(color, hint.usi, 'engine');
      else {
        const move = parseUsi(hint.usi)!;
        return [
          {
            orig: isDrop(move) ? { color, role: move.role } : makeSquareName(move.from),
            dest: isDrop(move) ? { color, role: move.role } : makeSquareName(move.from),
            brush: 'engine',
          },
        ];
      }
    }
    return [];
  }
  const instance = ctrl.getCeval();
  const hovering = instance.hovering();
  const { eval: nEval, sfen: nSfen, ceval: nCeval, threat: nThreat } = ctrl.node;

  let shapes: DrawShape[] = [];
  if (ctrl.retro?.showBadNode()) {
    return makeShapesFromUsi(color, ctrl.retro.showBadNode().usi, 'engineThreat');
  }
  if (hovering && hovering.sfen === nSfen)
    shapes = shapes.concat(makeShapesFromUsi(color, hovering.usi, 'engine'));
  if (instance.showAutoShapes() && ctrl.showComputer()) {
    if (nEval?.best) shapes = shapes.concat(makeShapesFromUsi(rcolor, nEval.best, 'engine'));
    if (!hovering && Number.parseInt(instance.multiPv())) {
      const curNodeBest = instance.enabled() && nCeval;
      const nextBest = curNodeBest ? nCeval.pvs[0].moves[0] : ctrl.nextNodeBest();
      if (nextBest)
        shapes = shapes.concat(
          makeShapesFromUsi(color, nextBest, curNodeBest ? 'engine' : 'engineThreat'),
        );
      if (
        instance.enabled() &&
        nCeval?.pvs[1] &&
        !(ctrl.threatMode() && nThreat && nThreat.pvs.length > 2)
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
  if (instance.enabled() && ctrl.threatMode() && nThreat && ctrl.showComputer()) {
    const [pv0, ...pv1s] = nThreat.pvs;

    shapes = shapes.concat(makeShapesFromUsi(rcolor, pv0.moves[0], 'engineThreat'));

    pv1s.forEach(pv => {
      const shift = winningChances.povDiff(rcolor, pv0, pv);
      if (shift >= 0 && shift < 0.2) {
        shapes = shapes.concat(makeShapesFromUsi(rcolor, pv.moves[0], 'engineThreatAlt'));
      }
    });
  }
  if (instance.showMoveAnnotation() && ctrl.showComputer())
    shapes.push(...moveAnnotation(ctrl.node));
  return shapes;
}

export function getIllegalShape(ctrl: AnalyseCtrl): DrawShape[] {
  const g = ctrl.data.game;
  if (
    g.status.name === 'illegalMove' &&
    g.illegalUsi &&
    g.plies === ctrl.node.ply &&
    g.lastMove === ctrl.node.usi
  ) {
    const parsed = parseUsi(g.illegalUsi)!;
    const to = makeSquareName(parsed.to);

    return [
      isDrop(parsed)
        ? {
            orig: { color: opposite(g.winner!), role: parsed.role },
            dest: to,
            brush: 'red',
          }
        : {
            orig: makeSquareName(parsed.from),
            dest: to,
            description: parsed.promotion ? '+' : undefined,
            brush: 'red',
          },
    ];
  } else return [];
}
