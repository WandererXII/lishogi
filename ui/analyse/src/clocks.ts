import { defined } from 'common/common';
import type { MaybeVNode } from 'common/snabbdom';
import { plyColor } from 'shogi/common';
import { h, type VNode } from 'snabbdom';
import { ops as treeOps } from 'tree';
import type AnalyseCtrl from './ctrl';

export function renderClockOf(ctrl: AnalyseCtrl, color: Color): MaybeVNode {
  const isActive = ctrl.turnColor() === color;
  if (ctrl.imported)
    return ctrl.synthetic ? renderClock(importedClock(ctrl, color), isActive) : undefined;

  const centis = !isActive ? ctrl.node.clock : ctrl.tree.getParentClock(ctrl.node, ctrl.path);
  const centisNormalized =
    ctrl.data.clock?.initial === 0 && defined(centis)
      ? Math.max(centis, ctrl.data.clock.byoyomi * 100)
      : centis;

  return renderClock(centisNormalized, isActive);
}

// imported moves store the time spent on them, not the time remaining
function importedClock(ctrl: AnalyseCtrl, color: Color): number | undefined {
  if (!treeOps.findInMainline(ctrl.tree.root, n => !!n.id && defined(n.clock))) return;

  let spent = 0;
  let mainTime = (ctrl.data.clock?.initial ?? 0) * 100;
  const increment = (ctrl.data.clock?.increment ?? 0) * 100;

  for (const node of ctrl.nodeList.slice(1)) {
    if (plyColor(node.ply - 1) !== color) continue;
    if (!defined(node.clock)) return;
    spent += node.clock;
    mainTime = Math.max(mainTime - node.clock, 0) + increment;
  }

  // without a time control only the total time used is known
  if (!ctrl.data.clock) return spent;
  return mainTime || ctrl.data.clock.byoyomi * 100;
}

function renderClock(centis: number | undefined, active: boolean): MaybeVNode {
  if (!defined(centis)) return;
  else
    return h(
      'div.analyse__clock',
      {
        class: { active },
      },
      h('div.time', clockContent(centis)),
    );
}

function clockContent(centis: number): Array<string | VNode> {
  const date = new Date(centis * 10);
  const millis = date.getUTCMilliseconds();
  const sep = ':';
  const baseStr = pad2(date.getUTCMinutes()) + sep + pad2(date.getUTCSeconds());
  if (centis >= 360000) return [Math.floor(centis / 360000) + sep + baseStr];
  return centis >= 3000
    ? [baseStr]
    : [baseStr, h('tenths', `.${Math.floor(millis / 100).toString()}`)];
}

function pad2(num: number): string {
  return (num < 10 ? '0' : '') + num;
}
