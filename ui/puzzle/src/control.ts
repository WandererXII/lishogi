import { ops as treeOps, path as treePath } from 'tree';
import type { KeyboardController } from './interfaces';

export function next(ctrl: KeyboardController): void {
  const child = ctrl.vm.node.children[0];
  if (!child) return;
  ctrl.userJump(ctrl.vm.path + child.id);
}

export function prev(ctrl: KeyboardController): void {
  ctrl.userJump(treePath.init(ctrl.vm.path));
}

export function last(ctrl: KeyboardController): void {
  const toInit = !treePath.contains(ctrl.vm.path, ctrl.vm.initialPath);
  ctrl.userJump(toInit ? ctrl.vm.initialPath : treePath.fromNodeList(ctrl.vm.mainline));
}

export function first(ctrl: KeyboardController): void {
  const toInit =
    ctrl.vm.path !== ctrl.vm.initialPath && treePath.contains(ctrl.vm.path, ctrl.vm.initialPath);
  ctrl.userJump(toInit ? ctrl.vm.initialPath : treePath.root);
}

export function enterVariation(ctrl: KeyboardController): void {
  const child = ctrl.vm.node.children[1];
  if (child) ctrl.userJump(ctrl.vm.path + child.id);
}

export function exitVariation(ctrl: KeyboardController): void {
  if (ctrl.vm.mainline.includes(ctrl.vm.node)) return;
  const path = treeOps.lastForkPath(ctrl.vm.nodeList);
  if (path !== undefined) ctrl.userJump(path);
}
