import * as game from 'game';
import { path as treePath } from 'tree';
import type RoundController from './ctrl';
import { markVariations } from './forecast';
import * as round from './round';

// moves the player makes on the board once the game is over, never sent to the server
export default class VariationsController {
  constructor(readonly ctrl: RoundController) {}

  enabled = (): boolean => {
    const d = this.ctrl.data;
    return game.replayable(d) && !d.player.spectator;
  };

  exist = (): boolean => {
    const { mainline } = this.ctrl;
    return (
      this.enabled() &&
      mainline.some((n, i) => n.children.length > (i === mainline.length - 1 ? 0 : 1))
    );
  };

  includes = (path: Tree.Path): boolean =>
    this.enabled() && !treePath.contains(this.ctrl.gamePath(), path);

  play = (usi: Usi, withSound = false): void => {
    const { ctrl } = this;
    const node = round.nextNode(ctrl.data, ctrl.node, usi);
    if (node) {
      const path = ctrl.tree.addNode(node, ctrl.path)!;
      markVariations(ctrl.lastNode());
      ctrl.jump(path, withSound);
    } else ctrl.jump(ctrl.path);
    ctrl.redraw();
  };

  removeFrom = (path: Tree.Path): void => {
    const { ctrl } = this;
    if (treePath.contains(ctrl.path, path)) ctrl.userJump(treePath.init(path), true);
    ctrl.tree.deleteNodeAt(path);
    ctrl.restoreLocalGlyphs();
    markVariations(ctrl.lastNode());
  };
}
