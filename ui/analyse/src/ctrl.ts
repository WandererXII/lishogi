import cevalCtrl from 'ceval/ctrl';
import { cevalRestarter } from 'ceval/restarter';
import type { CevalCtrl, EvalMeta, NodeEvals } from 'ceval/types';
import { isEvalBetter } from 'ceval/util';
import { loadPieceSpriteByVariant } from 'common/assets';
import {
  defined,
  type Prop,
  prop,
  requestIdleCallbackWithFallback,
  useJapanese,
} from 'common/common';
import { analysis } from 'common/links';
import { getPerfIcon } from 'common/perf-icons';
import { type StoredBooleanProp, storedProp } from 'common/storage';
import throttle from 'common/throttle';
import { debounce } from 'common/timings';
import * as game from 'game';
import { i18n, i18nPluralSame } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { flipMetaPlayers, plyColor, usiToRole } from 'shogi/common';
import { baseGlyphs } from 'shogi/glyphs';
import { isImpasse as impasse } from 'shogi/impasse';
import { makeNotation } from 'shogi/notation';
import { Shogiground } from 'shogiground';
import type { Api as ShogigroundApi } from 'shogiground/api';
import type { Config as ShogigroundConfig } from 'shogiground/config';
import type { DrawShape } from 'shogiground/draw';
import type * as sg from 'shogiground/types';
import { eagleLionAttacks, falconLionAttacks } from 'shogiops/attacks';
import {
  shogigroundDropDests,
  shogigroundMoveDests,
  shogigroundSecondLionStep,
  usiToSquareNames,
} from 'shogiops/compat';
import { isHandicap as sgIsHandicap } from 'shogiops/handicaps';
import type { Position, PositionError } from 'shogiops/position/position';
import type { Chushogi } from 'shogiops/position/rules/chushogi';
import { promotableOnDrop, promote } from 'shogiops/position/util';
import { makeHandsSfen, parseSfen } from 'shogiops/sfen';
import type { NormalMove, Outcome, Piece } from 'shogiops/types';
import {
  makeSquareName,
  makeUsi,
  opposite,
  parseSquareName,
  parseUsi,
  type Result,
  squareDist,
} from 'shogiops/util';
import { build as makeTree, type TreeWrapper, ops as treeOps, path as treePath } from 'tree';
import { Ctrl as ActionMenuCtrl } from './action-menu';
import { compute as computeAutoShapes, getIllegalShape } from './auto-shape';
import { Autoplay, type AutoplayDelay } from './autoplay';
import { type EvalCache, make as makeEvalCache } from './eval-cache';
import { make as makeForecast } from './forecast/forecast-ctrl';
import type { ForecastCtrl } from './forecast/interfaces';
import { type ForkCtrl, make as makeFork } from './fork';
import { makeConfig } from './ground';
import type { AnalyseData, AnalyseOpts, NvuiPlugin, ServerEvalData } from './interfaces';
import * as keyboard from './keyboard';
import { nextGlyphSymbol } from './node-finder';
import { make as makePractice, type PracticeCtrl } from './practice/practice-ctrl';
import { make as makeRetro, type RetroCtrl } from './retrospect/retro-ctrl';
import { make as makeSocket, type Socket } from './socket';
import * as speech from './speech';
import type GamebookPlayCtrl from './study/gamebook/gamebook-play-ctrl';
import type { StudyCtrl } from './study/interfaces';
import makeStudy from './study/study-ctrl';
import { type TreeView, ctrl as treeViewCtrl } from './tree-view/tree-view';
import * as util from './util';

const li = window.lishogi;

export default class AnalyseCtrl {
  data: AnalyseData;

  tree!: TreeWrapper;
  socket!: Socket;
  shogiground: ShogigroundApi;
  ceval!: CevalCtrl;
  evalCache!: EvalCache;

  // current tree state, cursor, and denormalized node lists
  path!: Tree.Path;
  node!: Tree.Node;
  nodeList!: Tree.Node[];
  mainline!: Tree.Node[];

  // sub controllers
  actionMenu!: ActionMenuCtrl;
  autoplay!: Autoplay;
  forecast?: ForecastCtrl;
  retro?: RetroCtrl;
  fork!: ForkCtrl;
  practice?: PracticeCtrl;
  study?: StudyCtrl;

  // state flags
  justPlayedUsi?: string;
  autoScrollRequested = false;
  redirecting = false;
  onMainline = true;
  synthetic!: boolean; // false if coming from a real game
  imported!: boolean; // true if coming from kif or csa
  ongoing!: boolean; // true if real game is ongoing
  lionFirstMove: NormalMove | undefined;

  // display flags
  flipped = false;
  embed: boolean;
  showComments = true; // whether to display comments in the move tree
  showComputer: StoredBooleanProp = storedProp('analyse.show-computer', true);
  keyboardHelp: boolean = location.hash === '#keyboard';
  continueWith: boolean = location.hash === '#continue-with';
  studyModal: Prop<boolean> = prop(false);
  threatMode: Prop<boolean> = prop(false);
  treeView: TreeView;

  // underboard inputs
  sfenInput?: string;
  kifInput?: string;
  csaInput?: string;
  urlInput?: string;

  // other paths
  initialPath: Tree.Path;
  plyRequested = false; // by the url, even if it is the initial position
  contextMenuPath?: Tree.Path;
  gamePath?: Tree.Path;

  // misc
  nvui?: NvuiPlugin;
  onlineUsers?: string[]; // from crowd
  offeringRematch = false;

  pvUsiQueue: Usi[] = []; // starts with the move waiting for a reply
  localWork = false; // moves that a page reload would lose

  constructor(
    readonly opts: AnalyseOpts,
    readonly redraw: Redraw,
  ) {
    this.data = opts.data;
    this.embed = opts.embed;
    this.treeView = treeViewCtrl(opts.embed ? 'inline' : 'column');

    if (this.data.forecast) this.forecast = makeForecast(this.data.forecast, this.data, redraw);

    if (li.modules.analyseNvui) this.nvui = li.modules.analyseNvui(redraw);

    this.instanciateEvalCache();

    this.initialize(this.data, false);

    this.instanciateCeval();

    this.initialPath = treePath.root;

    const params = new URLSearchParams(window.location.search);
    const loc = window.location;
    const intHash = loc.hash === '#last' ? this.tree.lastPly() : Number.parseInt(loc.hash.slice(1));
    this.plyRequested = !Number.isNaN(intHash);
    // remove location hash - http://stackoverflow.com/questions/1397329/how-to-remove-the-hash-from-window-location-with-javascript-without-page-refresh/5298684#5298684
    // and remove moves query param
    if (intHash || params.has('moves')) {
      if (params.has('moves')) this.localWork = true;
      params.delete('moves');
      window.history.replaceState(
        '',
        document.title,
        loc.pathname + (params.size ? '?' : '') + params.toString(),
      );
    }
    if (intHash)
      this.initialPath = treeOps.takePathWhile(
        treeOps.mainlineNodeList(this.tree.root),
        n => n.ply <= intHash,
      );

    this.setPath(this.initialPath);

    this.shogiground = Shogiground();
    this.onToggleComputer();
    this.startCeval();
    cevalRestarter(() => {
      if (this.ceval.enabled()) this.toggleCeval();
    });
    const evalParam = params.get('evaluation') || params.get('eval');
    if (evalParam !== null) {
      requestIdleCallbackWithFallback(() => this.ensureCevalState(evalParam === '1'));
    }

    this.study = opts.study
      ? makeStudy(opts.study, this, (opts.tagTypes || '').split(','))
      : undefined;
    this.setOrientation();

    this.shogiground.set(makeConfig(this), true);
    this.showGround(true);

    if (location.hash === '#practice' || this.study?.data.chapter.practice) this.togglePractice();
    else if (location.hash === '#menu') this.actionMenu.open = true;

    keyboard.bind(this);

    li.pubsub.on('jump', (ply: any) => {
      this.jumpToMain(Number.parseInt(ply));
      this.redraw();
    });

    li.pubsub.on('analysis.change.trigger', this.onChange);
    li.pubsub.on('analysis.chart.click', index => {
      this.jumpToIndex(index);
      this.redraw();
    });

    li.sound && speech.setup();
  }

  initialize(data: AnalyseData, merge: boolean): void {
    this.data = data;
    this.synthetic = data.game.id === 'synthetic';
    this.imported = game.imported(data);
    this.ongoing = !this.synthetic && game.playable(data);

    loadPieceSpriteByVariant(this.data.game.variant.key);

    const prevTree = merge && this.tree.root;
    this.tree = makeTree(treeOps.reconstruct(this.data.treeParts));
    if (prevTree) treeOps.mergeLocal(this.tree.root, prevTree);
    this.initNotation();

    this.actionMenu = new ActionMenuCtrl();
    this.autoplay?.stop();
    this.autoplay = new Autoplay(this);
    if (!this.socket) this.socket = makeSocket(this.opts.socketSend, this);
    this.gamePath =
      this.synthetic || this.ongoing
        ? undefined
        : treePath.fromNodeList(treeOps.mainlineNodeList(this.tree.root));
    this.fork = makeFork(this);

    li.sound.loadGameSounds();
  }

  setOrientation = (): void => {
    const userId = document.body.dataset.user;
    const players = this.study?.data.postGameStudy?.players;
    const userOrientation =
      players &&
      (players.sente.userId === userId
        ? 'sente'
        : players.gote.userId === userId
          ? 'gote'
          : undefined);
    this.flipped = !!(userOrientation && this.data.orientation !== userOrientation);
    flipMetaPlayers(userOrientation || this.data.orientation);
  };

  private setPath = (path: Tree.Path): void => {
    this.path = path;
    this.nodeList = this.tree.getNodeList(path);
    this.node = treeOps.last(this.nodeList) as Tree.Node;
    this.mainline = treeOps.mainlineNodeList(this.tree.root);
    this.onMainline = this.tree.pathIsMainline(path);
    this.lionFirstMove = undefined;
    this.sfenInput = undefined;
    this.kifInput = undefined;
    this.csaInput = undefined;
    this.urlInput = undefined;
  };

  flip = (): void => {
    this.flipped = !this.flipped;
    this.shogiground.set({
      orientation: this.bottomColor(),
    });
    if (this.practice) this.restartPractice();
    flipMetaPlayers(this.bottomColor());
    if (this.opts.mode === 'replay')
      history.replaceState(
        null,
        '',
        `/${this.data.game.id}/${this.bottomColor()}${location.search}#${this.node.ply}`,
      );
    this.redraw();
  };

  bottomColor(): Color {
    return this.flipped ? opposite(this.data.orientation) : this.data.orientation;
  }

  bottomIsSente = (): boolean => this.bottomColor() === 'sente';

  getOrientation(): Color {
    // required by ui/ceval
    return this.bottomColor();
  }
  getNode(): Tree.Node {
    // required by ui/ceval
    return this.node;
  }

  turnColor(): Color {
    return plyColor(this.node.ply);
  }

  togglePlay(delay: AutoplayDelay): void {
    this.autoplay.toggle(delay);
    this.actionMenu.open = false;
  }

  private showGround(skip?: boolean): void {
    this.onChange();
    if (!skip) this.shogiground.set(this.makeSgOpts());
    this.setAutoShapes();
    this.setShapes(this.node.shapes as DrawShape[] | undefined);
  }

  // allows moving after game end - use pos.isEnd, if needed
  private getMoveDests(posRes: Result<Position>): sg.MoveDests {
    if (this.embed) return new Map();
    else
      return posRes.unwrap(
        pos => shogigroundMoveDests(pos),
        _ => new Map(),
      );
  }

  private getDropDests(posRes: Result<Position>): sg.DropDests {
    if (this.embed) return new Map();
    return posRes.unwrap(
      pos => shogigroundDropDests(pos),
      _ => new Map(),
    );
  }

  makeSgOpts(): ShogigroundConfig {
    const node = this.node;
    const color = this.turnColor();
    const posRes = this.position(this.node);
    const dests = this.getMoveDests(posRes);
    const drops = this.getDropDests(posRes);
    const movableColor = this.gamebookPlay()
      ? this.data.orientation
      : this.practice
        ? this.bottomColor()
        : dests.size > 0 || drops.size > 0
          ? color
          : undefined;
    const splitSfen = node.sfen.split(' ');
    const lastRole = node.usi ? usiToRole(node.usi) : undefined;
    const config: ShogigroundConfig = {
      sfen: {
        board: splitSfen[0],
        hands: splitSfen[2],
      },
      turnColor: color,
      activeColor: this.embed ? undefined : movableColor,
      movable: {
        dests: this.embed || movableColor !== color ? new Map() : dests,
      },
      droppable: {
        dests: this.embed || movableColor !== color ? new Map() : drops,
      },
      checks: node.check,
      lastDests: node.usi ? usiToSquareNames(node.usi) : [],
      lastPiece: lastRole ? { color: opposite(color), role: lastRole } : undefined,
      drawable: {
        squares: [],
      },
    };
    config.premovable = {
      enabled: config.activeColor && config.turnColor !== config.activeColor,
    };
    config.predroppable = {
      enabled: config.activeColor && config.turnColor !== config.activeColor,
    };
    return config;
  }

  private captureRegex = /[a-z]/gi;

  private onChange: () => void = throttle(300, () => {
    li.pubsub.emit(
      'analysis.change',
      this.node.sfen,
      this.path,
      this.onMainline ? this.node.ply : false,
    );
  });

  private updateHref: () => void = debounce(() => {
    if (!this.opts.study && !this.synthetic)
      window.history.replaceState(null, '', `#${this.node.ply}`);
  }, 500);

  autoScroll(): void {
    this.autoScrollRequested = true;
  }

  playedLastMoveMyself = (): boolean =>
    !!this.justPlayedUsi && this.node.usi === this.justPlayedUsi;

  jump(path: Tree.Path, keepUsiQueue = false): void {
    const pathChanged = path !== this.path;
    if (pathChanged && !keepUsiQueue) this.pvUsiQueue = [];
    const isForwardStep = pathChanged && path.length == this.path.length + 2;
    this.setPath(path);
    this.showGround();

    if (pathChanged) {
      if (this.study) this.study.setPath(path, this.node);
      if (isForwardStep) {
        // initial position
        if (!this.node.usi) li.sound.move();
        else if (!this.playedLastMoveMyself()) li.sound.move(this.node.capture);
      }
      this.threatMode(false);
      this.ceval.stop();
      this.startCeval();
      speech.node(this.node, this.data.game.variant.key);
    }
    this.justPlayedUsi = undefined;
    this.updateHref();
    this.autoScroll();
    if (pathChanged) {
      if (this.retro) this.retro.onJump();
      if (this.practice) this.practice.onJump();
      if (this.study) this.study.onJump();
    }
    li.pubsub.emit('ply', this.node.ply);
  }

  userJump = (path: Tree.Path): void => {
    this.autoplay.stop();
    this.shogiground.selectSquare(null);
    if (this.practice) {
      const prev = this.path;
      this.practice.preUserJump(prev, path);
      this.jump(path);
      this.practice.postUserJump(prev, this.path);
    } else this.jump(path);
  };

  private canJumpTo(path: Tree.Path): boolean {
    return !this.study || this.study.canJumpTo(path);
  }

  userJumpIfCan(path: Tree.Path): void {
    if (this.canJumpTo(path)) this.userJump(path);
  }

  // for jumps that contributors can make anywhere
  userJumpIfRevealed(path: Tree.Path): void {
    if (!this.study || this.study.isRevealed(path)) this.userJump(path);
  }

  mainlinePathToPly(ply: Ply): Tree.Path {
    return treeOps.takePathWhile(this.mainline, n => n.ply <= ply);
  }

  jumpToMain = (ply: Ply): void => {
    this.userJumpIfRevealed(this.mainlinePathToPly(ply));
  };

  private analysedMainline(): Tree.Node[] {
    return this.study?.serverEval.analysedMainline() || this.mainline;
  }

  private jumpToAnalysed(index: number): void {
    this.userJumpIfRevealed(treePath.fromNodeList(this.analysedMainline().slice(0, index + 1)));
  }

  jumpToIndex = (index: number): void => {
    this.jumpToAnalysed(index + 1);
  };

  jumpToGlyphSymbol(color: Color, symbol: string): void {
    const line = this.analysedMainline();
    const node = nextGlyphSymbol(color, symbol, line, this.node.ply);
    if (node) this.jumpToAnalysed(line.indexOf(node));
    this.redraw();
  }

  reloadData(data: AnalyseData, merge: boolean): void {
    this.initialize(data, merge);
    this.redirecting = false;
    this.pvUsiQueue = [];
    if (!merge) this.localWork = false;
    this.setPath(treePath.root);
    this.instanciateCeval();
    this.instanciateEvalCache();
    this.shogiground.set(makeConfig(this), true);
  }

  changeNotation(notation: string): void {
    this.redirecting = true;
    window.lishogi.xhr
      .json('POST', '/analysis/notation', { formData: { notation } })
      .then((data: AnalyseData) => {
        this.reloadData(data, false);
        this.localWork = true;
        const $selSpan = $('.mselect__label span');
        const icon = getPerfIcon(data.game.variant.key);
        $selSpan.attr('data-icon', icon);
        $selSpan.text(i18nVariant(data.game.variant.key));
        $('nav.mselect__list a').each(function (this: HTMLElement) {
          $(this).toggleClass('current', $(this).data('icon') === icon);
        });
        this.userJump(this.mainlinePathToPly(this.tree.lastPly()));
        this.redraw();
      })
      .catch(error => {
        try {
          const res = error as Response;
          res.text().then(t => {
            alert(t);
          });
        } catch {
          alert(`Cannot import notation - ${error}`);
        }
        this.redirecting = false;
        this.redraw();
      });
  }

  changeSfen(sfen: Sfen): void {
    this.redirecting = true;
    window.location.href = analysis(this.data.game.variant.key, sfen);
  }

  // // to show relevant stuff immediately and not wait on addNode
  private prepareForAddNode(usi: Usi): void {
    const pos = this.position(this.node);
    const md = parseUsi(usi);
    if (pos.isOk && md && pos.value.isLegal(md)) {
      const next = pos.value.play(md);

      const handsSfen = makeHandsSfen(next.rules, next.hands);
      this.shogiground.set({
        turnColor: this.shogiground.state.activeColor as Color,
        activeColor: opposite(this.shogiground.state.activeColor as Color),
        sfen: {
          hands: handsSfen,
        },
        checks: next.isCheck(),
        premovable: {
          enabled: true,
        },
        predroppable: {
          enabled: true,
        },
      });
    }
  }

  userDrop = (piece: Piece, key: Key, prom: boolean): void => {
    let role = piece.role;
    if (prom && promotableOnDrop(this.data.game.variant.key)(piece))
      role = promote(this.data.game.variant.key)(role) || role;
    const usi = makeUsi({ role: role, to: parseSquareName(key) });
    this.justPlayedUsi = usi;
    li.sound.move();
    this.sendUsi(usi);
  };

  userMove = (orig: Key, dest: Key, prom: boolean, capture?: sg.Piece): void => {
    if (this.data.game.variant.key === 'chushogi') {
      this.chushogiUserMove(orig, dest, prom, capture);
      return;
    }

    const usi = orig + dest + (prom ? '+' : '');
    this.justPlayedUsi = usi;
    li.sound.move(!!capture);
    this.sendUsi(usi);
  };

  sendUsi = (usi: string, usiQueue: Usi[] = [usi]): void => {
    this.pvUsiQueue = usiQueue;
    const socUsi: any = {
      usi: usi,
      variant: this.data.game.variant.key,
      sfen: this.node.sfen,
      path: this.path,
    };
    if (this.practice) this.practice.onUserMove();
    this.prepareForAddNode(usi);
    this.socket.sendAnaUsi(socUsi);
    this.redraw();
  };

  private chushogiUserMove = (orig: Key, dest: Key, prom: boolean, capture?: sg.Piece): void => {
    li.sound.move(!!capture);

    const posRes = this.position(this.node);
    const piece = posRes.isOk && posRes.value.board.pieceAt(parseSquareName(orig))!;
    if (
      piece &&
      this.lionFirstMove === undefined &&
      squareDist(parseSquareName(orig), parseSquareName(dest)) === 1 &&
      (['lion', 'lionpromoted'].includes(piece.role) ||
        (piece.role === 'eagle' &&
          eagleLionAttacks(parseSquareName(orig), piece.color).has(parseSquareName(dest))) ||
        (piece.role === 'falcon' &&
          falconLionAttacks(parseSquareName(orig), piece.color).has(parseSquareName(dest))))
    ) {
      const pos = posRes.value as Chushogi;
      this.shogiground.set({
        activeColor: pos.turn,
        turnColor: pos.turn,
        movable: {
          dests: shogigroundSecondLionStep(pos, orig, dest),
        },
        drawable: {
          squares: [{ key: dest, className: 'force-selected' }],
        },
      });
      this.shogiground.selectSquare(dest, false, true);
      this.lionFirstMove = {
        from: parseSquareName(orig),
        to: parseSquareName(dest),
      };
    } else {
      const hadMid =
        this.lionFirstMove !== undefined && makeSquareName(this.lionFirstMove.to) !== dest;
      const move: NormalMove = {
        from: hadMid ? this.lionFirstMove!.from : parseSquareName(orig),
        to: parseSquareName(dest),
        promotion: prom,
        midStep: hadMid ? this.lionFirstMove!.to : undefined,
      };
      this.lionFirstMove = undefined;
      const usi = makeUsi(move);
      this.justPlayedUsi = usi;
      this.sendUsi(usi);
    }
  };

  cancelLionMidMove(): void {
    this.lionFirstMove = undefined;
    this.shogiground.selectSquare(null);
    this.shogiground.setSquareHighlights([]);
    this.showGround();
  }

  onPremoveSet = (): void => {
    if (this.study) this.study.onPremoveSet();
  };

  addNode(node: Tree.Node, path: Tree.Path): void {
    const isNew = !this.tree.pathExists(path + node.id);
    const newPath = this.tree.addNode(node, path);
    if (!newPath) {
      this.redraw();
      return;
    }
    if (isNew && !this.study?.isWriting()) this.localWork = true;
    const parent = this.tree.nodeAtPath(path);
    if (node.usi) {
      node.notation = makeNotation(parent.sfen, this.data.game.variant.key, node.usi, parent.usi);
      node.capture =
        (parent.sfen.split(' ')[0].match(this.captureRegex) || []).length >
        (node.sfen.split(' ')[0].match(this.captureRegex) || []).length;
    }
    const queue = this.pvUsiQueue;
    const onLine = path === this.path && node.usi === queue[0];
    if (onLine) queue.shift();
    this.jump(newPath, onLine);
    this.redraw();
    // the queue is replaced once the line is left
    if (onLine && queue.length)
      setTimeout(() => {
        if (this.pvUsiQueue === queue) this.playUsiList(queue);
      }, 100);
    else this.shogiground.playPremove();
  }

  deleteNode(path: Tree.Path): void {
    const node = this.tree.nodeAtPath(path);
    if (!node) return;
    const count = treeOps.countChildrenAndComments(node);
    if (
      (count.nodes >= 10 || count.comments > 0) &&
      !confirm(
        `${i18n('delete').toUpperCase()}: ${i18nPluralSame('nbMoves', count.nodes)}${count.comments ? ` and ${util.plural('comment', count.comments)}` : ''}?`,
      )
    )
      return;
    this.tree.deleteNodeAt(path);
    if (treePath.contains(this.path, path)) this.userJump(treePath.init(path));
    else this.jump(this.path);
    if (this.study) this.study.deleteNode(path);
  }

  promote(path: Tree.Path, toMainline: boolean): void {
    this.tree.promoteAt(path, toMainline);
    this.jump(path);
    if (this.study) this.study.promote(path, toMainline);
  }

  forceVariation(path: Tree.Path, force: boolean): void {
    this.tree.forceVariationAt(path, force);
    this.jump(path);
    if (this.study) this.study.forceVariation(path, force);
  }

  reset(): void {
    this.pvUsiQueue = [];
    this.showGround();
    this.justPlayedUsi = undefined;
    this.redraw();
  }

  currentEvals(): NodeEvals {
    return {
      server: this.node.eval,
      client: this.node.ceval,
    };
  }

  nextNodeBest(): Usi | undefined {
    return treeOps.withMainlineChild(this.node, (n: Tree.Node) =>
      n.eval ? n.eval.best : undefined,
    );
  }

  setAutoShapes = (): void => {
    const baseShapes = computeAutoShapes(this);
    this.shogiground.setAutoShapes(baseShapes.length ? baseShapes : getIllegalShape(this));
  };

  setShapes = (shapes?: DrawShape[]): void => {
    if (shapes) this.shogiground.setShapes(shapes);
  };

  setGlyph = (path: string, glyph: Tree.Glyph): void => {
    const node = this.tree.nodeAtPath(path);
    if (!node) return;

    const glyphs = node.glyphs || [];

    // unset glyph or add one unique base glyph
    node.glyphs = glyphs.some(g => g.id === glyph.id)
      ? glyphs.filter(g => g.id !== glyph.id)
      : [...glyphs.filter(g => !baseGlyphs.some(bg => bg.id === g.id)), glyph];

    this.redraw();
  };

  private initNotation = (): void => {
    const variant = this.data.game.variant.key;
    const captureRegex = this.captureRegex;
    function update(node: Tree.Node, prev?: Tree.Node) {
      if (prev && node.usi && !node.notation) {
        node.notation = makeNotation(prev.sfen, variant, node.usi, prev.usi);
        node.capture =
          (prev.sfen.split(' ')[0].match(captureRegex) || []).length >
          (node.sfen.split(' ')[0].match(captureRegex) || []).length;
      }
      node.children.forEach(c => {
        update(c, node);
      });
    }
    update(this.tree.root);
  };

  private onNewCeval = (ev: Tree.ClientEval, path: Tree.Path, isThreat: boolean): void => {
    this.tree.updateAt(path, (node: Tree.Node) => {
      if (node.sfen !== ev.sfen && !isThreat) return;
      if (isThreat) {
        const threat = ev as Tree.LocalEval;
        if (
          !node.threat ||
          isEvalBetter(threat, node.threat) ||
          node.threat.maxDepth < threat.maxDepth
        )
          node.threat = threat;
      } else if (!node.ceval || isEvalBetter(ev, node.ceval)) node.ceval = ev;
      else if (!ev.cloud) {
        if (node.ceval.cloud && ev.maxDepth > node.ceval.depth) node.ceval = ev;
        else if (ev.maxDepth > node.ceval.maxDepth!) node.ceval.maxDepth = ev.maxDepth;
      }

      if (path === this.path) {
        this.setAutoShapes();
        if (!isThreat) {
          if (this.retro) this.retro.onCeval();
          if (this.practice) this.practice.onCeval();
          this.evalCache.onCeval();
          if (ev.cloud && !this.threatMode() && ev.depth >= this.ceval.effectiveMaxDepth())
            this.ceval.stop();
        }
        this.redraw();
      }
    });
  };

  private instanciateCeval(): void {
    if (this.ceval) this.ceval.destroy();
    this.ceval = cevalCtrl({
      variant: this.data.game.variant,
      initialSfen: this.data.game.initialSfen,
      possible: this.synthetic || !game.playable(this.data),
      emit: (ev: Tree.ClientEval, work: EvalMeta) => {
        this.onNewCeval(ev, work.path, work.threatMode);
      },
      setAutoShapes: this.setAutoShapes,
      clearEvals: () => this.tree.removeCeval(),
      startCeval: this.startCeval,
      confirmReload: () =>
        !this.localWork ||
        confirm(
          useJapanese()
            ? 'エンジンを変更するとページが再読み込みされ、保存されていない手や注釈は失われます。'
            : 'Changing the engine reloads the page. Unsaved moves and annotations will be lost.',
        ),
      redraw: this.redraw,
      ...(this.opts.study
        ? {
            storageKeyPrefix: 'practice',
            multiPvDefault: 1,
          }
        : {}),
    });
  }

  getCeval(): CevalCtrl {
    return this.ceval;
  }

  outcome(node?: Tree.Node): Outcome | undefined {
    return this.position(node || this.node).unwrap(
      pos => pos.outcome(),
      _ => undefined,
    );
  }

  isImpasse(node?: Tree.Node): boolean {
    node = node || this.node;
    return impasse(this.data.game.variant.key, node.sfen, this.data.game.initialSfen);
  }

  isHandicap(): boolean {
    return sgIsHandicap({
      rules: this.data.game.variant.key,
      sfen: this.data.game.initialSfen,
    });
  }

  position(node: Tree.Node): Result<Position, PositionError> {
    return parseSfen(this.data.game.variant.key, node.sfen, false);
  }

  canUseCeval(): boolean {
    return !this.node.fourfold && !this.outcome();
  }

  startCeval: () => void = throttle(800, () => {
    if (this.ceval.enabled()) {
      if (this.canUseCeval()) {
        this.ceval.start(this.path, this.nodeList, this.threatMode());
        this.evalCache.fetch(this.path, Number.parseInt(this.ceval.multiPv()));
      } else this.ceval.stop();
    }
  });

  toggleCeval = (): void => {
    if ((!this.showComputer() && !this.ceval.enabled()) || this.ceval.technology === 'none') return;
    this.ceval.toggle();
    this.setAutoShapes();
    this.startCeval();
    if (!this.ceval.enabled()) {
      this.threatMode(false);
      if (this.practice) this.togglePractice();
    }
    this.redraw();
  };

  toggleThreatMode = (): void => {
    if (!this.showComputer() || this.node.check) return;
    if (!this.ceval.enabled()) this.ceval.toggle();
    if (!this.ceval.enabled()) return;
    this.threatMode(!this.threatMode());
    if (this.threatMode() && this.practice) this.togglePractice();
    this.setAutoShapes();
    this.startCeval();
    this.redraw();
  };

  disableThreatMode = (): boolean => {
    return !!this.practice;
  };

  showEvalGauge(): boolean {
    return (
      this.hasAnyComputerAnalysis() &&
      this.ceval.showGauge() &&
      !this.outcome() &&
      this.showComputer()
    );
  }

  hasAnyComputerAnalysis(): boolean {
    return this.data.analysis ? true : this.ceval.enabled();
  }

  hasFullComputerAnalysis = (): boolean => {
    // the root has no eval when the start eval is unknown
    return this.mainline.slice(0, 2).some(n => Object.keys(n.eval || {}).length > 0);
  };

  private onToggleComputer() {
    if (!this.showComputer()) {
      this.tree.hideComputerVariations();
      if (this.ceval.enabled()) this.toggleCeval();
      this.shogiground.setAutoShapes([]);
    } else {
      this.tree.showComputerVariations();
      this.setAutoShapes();
    }
  }

  toggleComputer = (): void => {
    if (this.ceval.enabled()) this.toggleCeval();
    const value = !this.showComputer();
    this.showComputer(value);
    if (!value && this.practice) this.togglePractice();
    this.onToggleComputer();
    // the cursor may have been in a line that is now hidden
    this.jump(this.tree.longestValidPath(this.path));
    li.pubsub.emit('analysis.comp.toggle', value);
  };

  ensureCevalState(shouldBeRunning: boolean): void {
    if (!this.showComputer()) this.toggleComputer();
    if (this.ceval.enabled() !== shouldBeRunning) this.toggleCeval();
    if (this.threatMode() && shouldBeRunning) this.toggleThreatMode();
  }

  mergeAnalysisData(data: ServerEvalData): void {
    if (this.study && this.study.data.chapter.id !== data.ch) return;
    this.tree.merge(data.tree);
    this.initNotation();
    if (!this.showComputer()) this.tree.hideComputerVariations();
    this.data.analysis = data.analysis;
    if (this.study && data.serverEval) this.study.data.chapter.serverEval = data.serverEval;
    if (data.analysis)
      data.analysis.partial ??= data.serverEval
        ? !data.serverEval.done
        : !!treeOps.findInMainline(
            data.tree,
            n => n !== data.tree && this.partialAnalysisCallback(n),
          );
    if (this.retro) this.retro.onMergeAnalysisData();
    li.pubsub.emit('analysis.server.progress', this.data);
    this.redraw();
  }

  partialAnalysisCallback(n: Tree.Node): boolean {
    return !n.eval && !!n.children.length && n.ply <= 200 && n.ply > 0;
  }

  playUsi(usi: Usi): void {
    this.sendUsi(usi);
  }

  playUsiList(usiList: Usi[]): void {
    if (usiList[0]) this.sendUsi(usiList[0], usiList);
  }

  playBestMove(): void {
    const usi = this.nextNodeBest() || this.node.ceval?.pvs[0].moves[0];
    if (usi) this.playUsi(usi);
  }

  canEvalGet(): boolean {
    if (this.node.ply >= 15 && !this.opts.study) return false;

    // cloud eval does not support fourfold repetition
    const sfens = new Set();
    for (let i = this.nodeList.length - 1; i >= 0; i--) {
      const node = this.nodeList[i];
      const sfen = node.sfen.split(' ').slice(0, 3).join(' ');
      if (sfens.has(sfen)) return false;
      sfens.add(sfen);
    }
    return true;
  }

  instanciateEvalCache(): void {
    const upgradable = !!this.evalCache?.upgradable();
    this.evalCache = makeEvalCache({
      variant: this.data.game.variant.key,
      canGet: () => this.canEvalGet(),
      canPut: () =>
        this.ceval?.cachable &&
        this.data.evalPut &&
        this.canEvalGet() &&
        // if not in study, only put decent opening moves
        (this.opts.study || (!this.node.ceval!.mate && Math.abs(this.node.ceval!.cp!) < 99)),
      getNode: () => this.node,
      send: this.opts.socketSend,
      receive: this.onNewCeval,
      multiPv: () => Number.parseInt(this.ceval.multiPv()),
      enteringKingRule: () => this.ceval.enteringKingRule(),
    });
    this.evalCache.upgradable(upgradable);
  }

  toggleRetro = (): void => {
    if (this.retro) this.retro = undefined;
    else {
      this.retro = makeRetro(this, this.bottomColor());
      if (this.practice) this.togglePractice();
    }
    this.setAutoShapes();
  };

  // the server only renders the button if the game can have a rematch
  canRematch = (): boolean => !!this.opts.playerId && !!this.opts.$buttons?.find('.rematch').length;

  toggleRematch = (): void => {
    this.socket.send(this.offeringRematch ? 'rematch-no' : 'rematch-yes');
  };

  togglePractice = (): void => {
    if (this.practice || !this.ceval.possible) {
      this.practice = undefined;
      if (this.ceval.enabled()) this.toggleCeval();
    } else {
      if (this.retro) this.toggleRetro();
      this.practice = makePractice(this, 16);
    }
    this.setAutoShapes();
  };

  restartPractice(): void {
    this.practice = undefined;
    this.togglePractice();
  }

  gamebookPlay = (): GamebookPlayCtrl | undefined => {
    return this.study?.gamebookPlay();
  };

  isGamebook = (): boolean => !!this.study?.data.chapter.gamebook;

  // plies respect color - it is even if it's sente turn and vice versa
  // but move number is a separate thing
  // so instead of sending both
  // let's just count the offset
  plyOffset = (): number => {
    return game.plyOffset(this.data);
  };

  // Ideally we would just use node.clock
  // but we store remaining times for lishogi games as node.clock
  // for imports we store movetime as node.clock, because
  // that's what's provided next to each move
  getMovetime = (node: Tree.Node): number | undefined => {
    const offset = this.mainline[0].ply;
    if (defined(node.clock) && !this.study) {
      if (defined(this.data.game.moveCentis))
        return this.data.game.moveCentis[node.ply - 1 - offset];
      if (this.imported) return node.clock;
    }
    return;
  };
}
