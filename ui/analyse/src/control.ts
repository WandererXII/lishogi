import { ops as treeOps, path as treePath } from 'tree';
import type AnalyseCtrl from './ctrl';

export function canGoForward(ctrl: AnalyseCtrl): boolean {
  return ctrl.node.children.length > 0;
}

export function next(ctrl: AnalyseCtrl): void {
  const child = ctrl.node.children[0];
  if (child) ctrl.userJumpIfCan(ctrl.path + child.id);
}

export function prev(ctrl: AnalyseCtrl): void {
  ctrl.userJumpIfCan(treePath.init(ctrl.path));
}

export function last(ctrl: AnalyseCtrl): void {
  ctrl.userJumpIfCan(treePath.fromNodeList(ctrl.mainline));
}

export function first(ctrl: AnalyseCtrl): void {
  ctrl.userJump(treePath.root);
}

export function enterVariation(ctrl: AnalyseCtrl): void {
  const child = ctrl.node.children[1];
  if (child) ctrl.userJumpIfRevealed(ctrl.path + child.id);
}

export function exitVariation(ctrl: AnalyseCtrl): void {
  if (ctrl.onMainline) return;
  const path = treeOps.lastForkPath(ctrl.nodeList);
  if (path !== undefined) ctrl.userJump(path);
}
