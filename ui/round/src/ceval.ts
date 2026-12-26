import { cevalShapes } from 'ceval/auto-shapes';
import makeCeval from 'ceval/ctrl';
import { cevalRestarter } from 'ceval/restarter';
import type { CevalCtrl } from 'ceval/types';
import { confirmEngineReload, isEvalBetter } from 'ceval/util';
import throttle from 'common/throttle';
import * as game from 'game';
import { isImpasse } from 'shogi/impasse';
import type { DrawShape } from 'shogiground/draw';
import type { Outcome } from 'shogiops/types';
import type RoundController from './ctrl';

const positionKey = (sfen: Sfen): string => sfen.split(' ').slice(0, 3).join(' ');

// local engine, exists only once the game is over
export default class CevalController {
  instance?: CevalCtrl;
  private threatMode = false;
  private playback?: Timeout;

  constructor(readonly ctrl: RoundController) {}

  private available = (): boolean => {
    const d = this.ctrl.data;
    // the TV page moves on to the next game
    return !this.ctrl.nvui && !d.tv && game.replayable(d);
  };

  init = (): void => {
    if (this.instance || !this.available()) return;
    const { ctrl } = this;
    const { variant, initialSfen } = ctrl.data.game;
    this.instance = makeCeval({
      variant,
      initialSfen,
      possible: true,
      emit: (ev, work) => this.onEval(ev, work.path, work.threatMode),
      setAutoShapes: ctrl.setAutoShapes,
      clearEvals: () => ctrl.tree.removeCeval(),
      startCeval: this.start,
      confirmReload: () =>
        (!ctrl.variations.exist() && !ctrl.localGlyphs.size) || confirmEngineReload(),
      redraw: ctrl.redraw,
      ongoing: false,
      getNode: () => ctrl.node,
      getOrientation: () => ctrl.shogiground.state.orientation,
      currentEvals: () => ({ client: ctrl.node.ceval }),
      nextNodeBest: () => undefined,
      outcome: this.outcome,
      isImpasse: () => isImpasse(variant.key, ctrl.node.sfen, initialSfen),
      showComputer: () => true,
      showEvalGauge: this.showGauge,
      threatMode: () => this.threatMode,
      toggleThreatMode: this.toggleThreatMode,
      toggleCeval: this.toggle,
      playUsiList: this.playUsiList,
    });
    cevalRestarter(() => {
      if (this.instance?.enabled()) this.toggle();
    });
    this.start();
  };

  shapes = (): DrawShape[] => (this.instance ? cevalShapes(this.instance) : []);

  showGauge = (): boolean =>
    !!this.instance?.enabled() && this.instance.showGauge() && !this.outcome();

  // the board shows another node
  onJump = (): void => {
    if (!this.instance) return;
    this.threatMode = false;
    this.instance.stop();
    this.start();
  };

  toggle = (): void => {
    if (!this.instance || this.instance.technology === 'none') return;
    this.instance.toggle();
    if (!this.instance.enabled()) this.threatMode = false;
    this.start();
    this.ctrl.setAutoShapes();
    this.ctrl.redraw();
  };

  toggleThreatMode = (): void => {
    if (!this.instance || this.ctrl.node.check) return;
    if (!this.instance.enabled()) this.instance.toggle();
    if (!this.instance.enabled()) return;
    this.threatMode = !this.threatMode;
    this.start();
    this.ctrl.setAutoShapes();
    this.ctrl.redraw();
  };

  toggleShapes = (): void => {
    if (!this.instance) return;
    this.instance.showAutoShapes(!this.instance.showAutoShapes());
    this.ctrl.setAutoShapes();
    this.ctrl.redraw();
  };

  playBestMove = (): void => {
    const usi = this.ctrl.node.ceval?.pvs[0].moves[0];
    if (usi) this.playUsiList([usi]);
  };

  private playUsiList = (usiList: Usi[]): void => {
    const { ctrl } = this;
    clearTimeout(this.playback);
    if (!ctrl.variations.enabled()) return;
    ctrl.shogiground.selectSquare(null);
    const play = ([usi, ...rest]: Usi[]) => {
      ctrl.variations.play(usi, true);
      const { path } = ctrl;
      if (rest.length)
        this.playback = setTimeout(() => {
          if (ctrl.path === path) play(rest);
        }, 300);
    };
    if (usiList.length) play(usiList);
  };

  private start = throttle(800, (): void => {
    const { instance, ctrl } = this;
    if (!instance?.enabled()) return;
    if (this.outcome()) instance.stop();
    else instance.start(ctrl.path, ctrl.tree.getNodeList(ctrl.path), this.threatMode);
  });

  private onEval = (ev: Tree.LocalEval, path: Tree.Path, isThreat: boolean): void => {
    const { ctrl } = this;
    ctrl.tree.updateAt(path, node => {
      if (isThreat) {
        if (!node.threat || isEvalBetter(ev, node.threat) || node.threat.maxDepth < ev.maxDepth)
          node.threat = ev;
      } else if (node.sfen !== ev.sfen) return;
      else if (!node.ceval || isEvalBetter(ev, node.ceval)) node.ceval = ev;
      else if (ev.maxDepth > node.ceval.maxDepth!) node.ceval.maxDepth = ev.maxDepth;

      if (path === ctrl.path) {
        ctrl.setAutoShapes();
        ctrl.redraw();
      }
    });
  };

  private outcome = (): Outcome | undefined => {
    const { ctrl } = this;
    const outcome = ctrl.position(ctrl.node).unwrap(
      pos => pos.outcome(),
      () => undefined,
    );
    return outcome || (this.isFourfold() ? { result: 'draw', winner: undefined } : undefined);
  };

  private isFourfold = (): boolean => {
    const { tree, path, node } = this.ctrl;
    const key = positionKey(node.sfen);
    return tree.getNodeList(path).filter(n => positionKey(n.sfen) === key).length > 3;
  };
}
