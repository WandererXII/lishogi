import { cevalShapes, makeShapesFromUsi } from 'ceval/auto-shapes';
import { sfenColor } from 'shogi/common';
import type { DrawShape } from 'shogiground/draw';
import { opposite } from 'shogiground/util';
import { isDrop, makeSquareName, parseUsi } from 'shogiops/util';
import type AnalyseCtrl from './ctrl';

export function compute(ctrl: AnalyseCtrl): DrawShape[] {
  const color = sfenColor(ctrl.node.sfen);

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
  if (ctrl.retro?.showBadNode()) {
    return makeShapesFromUsi(color, ctrl.retro.showBadNode().usi, 'engineThreat');
  }
  return cevalShapes(ctrl.ceval);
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
