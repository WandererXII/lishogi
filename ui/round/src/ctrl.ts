import { requestIdleCallbackWithFallback } from 'common/common';
import { createDropdownMenu } from 'common/dropdown-menu';
import notify from 'common/notification';
import { prefs } from 'common/prefs';
import { wsIsReady, wsLastVersionTime, wsOnOpen } from 'common/ws';
import * as game from 'game';
import type { Player } from 'game/interfaces';
import * as status from 'game/status';
import { i18n, i18nFormat } from 'i18n';
import { type KeyboardMove, ctrl as makeKeyboardMove } from 'keyboard-move';
import { makeNotation } from 'shogi/notation';
import { Shogiground } from 'shogiground';
import type { Api as SgApi } from 'shogiground/api';
import type { Config as SgConfig } from 'shogiground/config';
import type { DrawShape } from 'shogiground/draw';
import type { State } from 'shogiground/state';
import type * as sg from 'shogiground/types';
import { samePiece } from 'shogiground/util';
import { eagleLionAttacks, falconLionAttacks } from 'shogiops/attacks';
import {
  checksSquareNames,
  scalashogiCharPair,
  shogigroundSecondLionStep,
  usiToSquareNames,
} from 'shogiops/compat';
import type { PositionError, Position as ShogiPosition } from 'shogiops/position/position';
import type { Chushogi } from 'shogiops/position/rules/chushogi';
import { handRoles, promotableOnDrop, promote, unpromote } from 'shogiops/position/util';
import { parseSfen } from 'shogiops/sfen';
import type { NormalMove, Piece, Role, Square } from 'shogiops/types';
import {
  defined,
  isDrop,
  makeSquareName,
  makeUsi,
  opposite,
  parseSquareName,
  parseUsi,
  type Result,
  squareDist,
} from 'shogiops/util';
import { build as makeTree, type TreeWrapper, ops as treeOps, path as treePath } from 'tree';
import * as blur from './blur';
import CevalController from './ceval';
import * as cevalSub from './ceval-sub';
import { ClockController } from './clock/clock-ctrl';
import {
  type CorresClockController,
  ctrl as makeCorresClock,
} from './corres-clock/corres-clock-ctrl';
import ForecastController, { gameNodes } from './forecast';
import * as ground from './ground';
import type {
  ApiEnd,
  ApiUsi,
  MoveMetadata,
  NvuiPlugin,
  Position,
  RoundData,
  RoundOpts,
  SocketOpts,
  SocketUsi,
} from './interfaces';
import * as keyboard from './keyboard';
import MoveOn from './move-on';
import MoveTimes from './move-times';
import PostGameController from './post-game';
import * as round from './round';
import { make as makeSocket, type RoundSocket } from './socket';
import * as speech from './speech';
import * as title from './title';
import TransientMove from './transient-move';
import * as util from './util';
import VariationsController from './variations';
import { gameOverModal, hasGameOverModal } from './view/game-over-modal';
import { userTxt } from './view/user';
import * as xhr from './xhr';

interface GoneBerserk {
  sente?: boolean;
  gote?: boolean;
}

type Timeout = number;

const li = window.lishogi;

type ConfirmableAction = 'abort' | 'resign' | 'draw' | 'pause';

export default class RoundController {
  data: RoundData;
  socket: RoundSocket;
  shogiground: SgApi;
  clock?: ClockController;
  corresClock?: CorresClockController;
  keyboardMove?: KeyboardMove;
  moveOn: MoveOn;

  tree: TreeWrapper;
  path!: Tree.Path;
  node!: Tree.Node;
  // moves of the game, without conditional premoves and variations
  mainline!: Tree.Node[];
  // the end of the game follows the last move, its clocks can differ
  atResult = false;
  forecast: ForecastController;
  variations: VariationsController;
  ceval: CevalController;
  moveTimes: MoveTimes;
  postGame: PostGameController;
  readonly localGlyphs: Map<Tree.Path, Tree.Glyph[]> = new Map();

  firstSeconds = true;
  flip = false;
  loading = false;
  loadingTimeout: number | undefined;
  redirecting = false;
  wasFocused: boolean = document.hasFocus();
  impasseHelp = false;
  postGameStudyOffer = false;
  transientMove: TransientMove;
  usiToSubmit?: SocketUsi;
  lionFirstMove?: NormalMove;
  goneBerserk: GoneBerserk = {};
  confirming?: { action: ConfirmableAction; timeout: Timeout };
  actionsMenu: ReturnType<typeof createDropdownMenu>;
  boardMenu: { open: boolean; unbind?: () => void } = { open: false };
  // will be replaced by view layer
  autoScroll: () => void = () => {};
  challengeRematched = false;
  shouldSendMoveTime = false;
  openStudyModal = false;
  lastPauseOfferAtTime?: number;
  nvui?: NvuiPlugin;
  simulPlayerMoved?: boolean;

  constructor(
    readonly opts: RoundOpts,
    readonly redraw: Redraw,
  ) {
    round.massage(opts.data);

    this.data = opts.data;
    this.actionsMenu = createDropdownMenu(redraw, { closeOnSelect: true });
    const d = this.data;

    this.forecast = new ForecastController(this);
    this.variations = new VariationsController(this);
    this.ceval = new CevalController(this);
    this.tree = makeTree(round.buildTree(d));
    this.setPath(treePath.fromNodeList(gameNodes(this.tree.root)));
    this.forecast.load();
    this.goneBerserk[d.player.color] = d.player.berserk;
    this.goneBerserk[d.opponent.color] = d.opponent.berserk;
    this.moveTimes = new MoveTimes(this);
    this.postGame = new PostGameController(this);
    this.atResult = this.isOver();

    this.shogiground = Shogiground(ground.makeConfig(this));
    this.setAutoShapes();

    setTimeout(() => {
      this.firstSeconds = false;
      this.redraw();
    }, 3000);

    this.socket = makeSocket(opts.socketSend, this);

    if (li.modules.roundNvui) this.nvui = li.modules.roundNvui(redraw) as NvuiPlugin;
    this.ceval.init();

    if (d.clock)
      this.clock = new ClockController(d, {
        onFlag: this.socket.outoftime,
        redraw: this.redraw,
        nvui: !!this.nvui,
      });
    else {
      this.makeCorrespondenceClock();
      setInterval(this.corresClockTick, 1000);
    }

    this.setQuietMode();

    this.moveOn = new MoveOn(this, 'move-on');
    this.transientMove = new TransientMove(this.socket);

    this.setKeyboardMove();

    if (!this.wasFocused)
      window.addEventListener(
        'focus',
        () => {
          this.wasFocused = true;
        },
        { once: true },
      );

    setTimeout(this.delayedInit, 200);

    setTimeout(this.showExpiration, 350);

    if (!document.referrer.includes('lishogi.service-worker'))
      setTimeout(this.showYourMoveNotification, 500);

    // at the end:
    li.pubsub.on('jump', ply => {
      this.cancelMoveOrDrop();
      this.jump(this.mainlinePathToPly(Number.parseInt(ply)));
      this.redraw();
    });

    li.pubsub.on('analysis.chart.click', (index: number) => {
      this.userJumpPly(this.tree.root.ply + index + 1);
    });

    li.pubsub.on('zen', () => {
      if (this.isPlaying()) {
        const zen = document.body.classList.toggle('zen');
        window.dispatchEvent(new Event('resize'));
        xhr.setZen(zen);
      }
    });

    wsOnOpen(() => {
      setTimeout(() => {
        if (!status.finished(d)) this.socket.versionCheck();
      }, 1000);
    });
    this.versionCheck();

    window.lishogi.sound.loadGameSounds(!!d.clock);
  }

  setPath(path: Tree.Path): void {
    if (path !== this.path) this.atResult = false;
    this.path = path;
    this.node = this.tree.nodeAtPath(path);
    this.mainline = gameNodes(this.tree.root);
    this.showClocks();
  }

  private isOver = (): boolean => status.finished(this.data) || status.aborted(this.data);

  canJumpToResult = (): boolean => this.isOver() && !this.atResult;

  jumpToResult = (): void => {
    this.userJump(this.gamePath());
    this.setAtResult(true);
    this.autoScroll();
    this.redraw();
  };

  private setAtResult = (v: boolean): void => {
    this.atResult = v;
    this.showClocks();
  };

  // once the game is over, the clocks follow the shown move
  private showClocks = (): void => {
    const { clock, data } = this;
    if (!clock || !this.isOver()) return;
    if (this.atResult) {
      const end = data.clock!;
      clock.setClock(data, end.sente, end.gote, end.sPeriods, end.gPeriods);
      return;
    }
    const nodes = this.tree.getNodeList(this.path);
    const nbMoves = nodes.filter((n, i) => n === this.mainline[i]).length - 1;
    const at = (color: Color) => {
      const after = this.moveTimes.clockAfter(color, nbMoves);
      return after
        ? { millis: after.centis * 10, periods: after.periods }
        : clock.initialClock(color);
    };
    const [sente, gote] = [at('sente'), at('gote')];
    clock.setClock(data, sente.millis / 1000, gote.millis / 1000, sente.periods, gote.periods);
  };

  setLocalGlyphs = (glyphs: Tree.Glyph[], path: Tree.Path): void => {
    if (glyphs.length) this.localGlyphs.set(path, glyphs);
    else this.localGlyphs.delete(path);
    this.tree.setLocalGlyphsAt(glyphs, path);
    if (path === this.path) this.setAutoShapes();
  };

  // forgets the ones of moves that are gone
  restoreLocalGlyphs = (): void => {
    this.localGlyphs.forEach((glyphs, path) => {
      if (!this.tree.setLocalGlyphsAt(glyphs, path)) this.localGlyphs.delete(path);
    });
  };

  lastNode = (): Tree.Node => this.mainline[this.mainline.length - 1];

  gamePath = (): Tree.Path => treePath.fromNodeList(this.mainline);

  private mainlinePathToPly(ply: Ply): Tree.Path {
    return treeOps.takePathWhile(this.mainline, n => n.ply <= ply);
  }

  position(node: Tree.Node): Result<ShogiPosition, PositionError> {
    return parseSfen(this.data.game.variant.key, node.sfen, false);
  }

  private showExpiration = () => {
    if (!this.data.expiration) return;
    this.redraw();
    setTimeout(this.showExpiration, 250);
  };

  private getIllegalShape = (): DrawShape | undefined => {
    if (
      this.data.game.status.name === 'illegalMove' &&
      this.data.game.illegalUsi &&
      !this.replaying()
    ) {
      const parsed = parseUsi(this.data.game.illegalUsi);
      if (!parsed) return;
      const to = makeSquareName(parsed.to);

      return isDrop(parsed)
        ? {
            orig: { color: opposite(this.data.game.winner!), role: parsed.role },
            dest: to,
            brush: 'red',
          }
        : {
            orig: makeSquareName(parsed.from),
            dest: to,
            description: parsed.promotion ? '+' : undefined,
            brush: 'red',
          };
    } else return;
  };

  private autoShapes = (): DrawShape[] => {
    const illegalShape = this.getIllegalShape();
    return [...(illegalShape ? [illegalShape] : []), ...this.ceval.shapes()];
  };

  setAutoShapes = (): void => this.shogiground.setAutoShapes(this.autoShapes());

  private onUserMove = (orig: Key, dest: Key, prom: boolean, meta: sg.MoveMetadata) => {
    if (this.data.game.variant.key === 'chushogi')
      return this.onChushogiMove(orig, dest, prom, meta);

    // to update hand immediately and not wait on apiUsi
    if (meta.captured) {
      const role = meta.captured.role as Role;
      const unpromotedRole = handRoles(this.data.game.variant.key).includes(role)
        ? role
        : unpromote(this.data.game.variant.key)(role) || role;
      this.shogiground.addToHand({
        role: unpromotedRole,
        color: opposite(meta.captured.color),
      });
    }
    const usi = orig + dest + (prom ? '+' : '');
    this.highlighCheck(usi);
    this.sendUsi(usi, meta);
  };

  private onUserDrop = (piece: Piece, key: Key, prom: boolean, meta: sg.MoveMetadata) => {
    let role = piece.role;
    if (prom && promotableOnDrop(this.data.game.variant.key)(piece))
      role = promote(this.data.game.variant.key)(role) || role;
    const usi = makeUsi({ role: role, to: parseSquareName(key) });
    this.highlighCheck(usi);
    this.sendUsi(usi, meta);
  };

  private onChushogiMove = (orig: Key, dest: Key, prom: boolean, meta: sg.MoveMetadata) => {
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
        checks: checksSquareNames(pos),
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
      this.sendUsi(usi, meta);
    }
  };

  cancelLionMidMove(): void {
    this.lionFirstMove = undefined;
    this.shogiground.selectSquare(null);
    this.shogiground.setSquareHighlights([]);
    this.jump(this.path);
  }

  private dests = (): { moves: sg.MoveDests; drops: sg.DropDests } => {
    const { forecast, node } = this;
    const myTurn = (node.ply % 2 === 0 ? 'sente' : 'gote') === this.data.player.color;
    if (
      !this.variations.enabled() &&
      (!this.isPlaying() ||
        forecast.phase() === 'stale' ||
        (!forecast.active && (this.replaying() || !(myTurn || forecast.canStart()))))
    )
      return { moves: new Map(), drops: new Map() };
    const pos = this.position(node);
    const illegal =
      !!this.data.game.isProMode && myTurn && !forecast.active && !this.variations.enabled();
    return { moves: util.getMoveDests(pos, illegal), drops: util.getDropDests(pos, illegal) };
  };

  // who can move what on the board
  movableConfig = (): SgConfig & Required<Pick<SgConfig, 'movable' | 'droppable'>> => {
    const { moves, drops } = this.dests();
    const turnColor = this.node.ply % 2 === 0 ? 'sente' : 'gote';
    const phase = this.forecast.phase();
    return {
      turnColor,
      activeColor: this.variations.enabled()
        ? turnColor
        : !this.isPlaying() || phase === 'stale' || (!phase && this.replaying())
          ? undefined
          : phase
            ? turnColor
            : this.data.player.color,
      movable: { dests: moves },
      droppable: { dests: drops },
    };
  };

  // to show check immediately and not wait on apiUsi
  highlighCheck(usi: Usi): void {
    const pos = this.position(this.node);
    const parsed = parseUsi(usi);
    if (parsed && pos.isOk && pos.value.isLegal(parsed)) {
      const next = pos.value.play(parsed);
      this.shogiground.set({
        checks: checksSquareNames(next),
      });
    }
  }

  private onMove = (_orig: Key, _dest: Key, _prom: boolean, captured?: Piece) => {
    if (status.prepaused(this.data)) return;
    li.sound.move(!!captured);
  };

  private onDrop = (_piece: Piece, _key: Key, _prom: boolean) => {
    if (status.prepaused(this.data)) return;
    li.sound.move();
  };

  private isSimulHost = () => {
    return this.data.simul && this.data.simul.hostId === this.opts.userId;
  };

  makeSgHooks = (): {
    onUserMove: NonNullable<State['movable']['events']['after']>;
    onUserDrop: NonNullable<State['droppable']['events']['after']>;
    onMove: NonNullable<State['events']['move']>;
    onDrop: NonNullable<State['events']['drop']>;
  } => ({
    onUserMove: this.onUserMove,
    onUserDrop: (piece, key, prom, meta) => this.onUserDrop(piece as Piece, key, prom, meta),
    onMove: (orig, dest, prom, captured) =>
      this.onMove(orig, dest, prom, captured as Piece | undefined),
    onDrop: (piece, key, prom) => this.onDrop(piece as Piece, key, prom),
  });

  replaying = (): boolean => this.node !== this.lastNode();

  // force repeats the jump even if already there
  userJump = (path: Tree.Path, force = false): void => {
    const unsentMove = !!this.usiToSubmit || !!this.lionFirstMove;
    this.cancelMoveOrDrop();
    this.lionFirstMove = undefined;
    this.setAtResult(false);
    this.shogiground.selectSquare(null);
    if (force || path !== this.path) {
      this.jump(path);
      speech.userJump(this);
    } else {
      if (unsentMove) this.jump(this.path);
      this.redraw();
    }
  };

  userJumpPly = (ply: Ply): void =>
    this.userJump(this.mainlinePathToPly(ply), ply !== this.node.ply);

  prevPath = (): Tree.Path => treePath.init(this.path);

  nextPath = (): Tree.Path => {
    const next = this.node.children[0];
    // conditional premoves aren't entered by going through the game
    return next && (this.forecast.active || this.variations.enabled() || this.replaying())
      ? this.path + next.id
      : this.path;
  };

  userJumpPlyDelta = (plyDelta: Ply): void => {
    const path = plyDelta < 0 ? this.prevPath() : this.nextPath();
    if (plyDelta < 0 && this.atResult) {
      this.userJump(this.path);
      this.autoScroll();
    } else if (plyDelta > 0 && path === this.gamePath() && path === this.path && this.isOver())
      this.jumpToResult();
    else this.userJump(path, true);
  };

  userJumpToEnd = (): void => {
    if (this.forecast.active) this.forecast.leave();
    else if (this.isOver()) this.jumpToResult();
    else this.userJump(this.gamePath(), this.replaying());
  };

  isPlaying = (): boolean => game.isPlayerPlaying(this.data);

  jump = (path: Tree.Path, withSound = true): void => {
    const isForwardStep = path.length === this.path.length + 2;
    const pathChanged = path !== this.path;
    this.setPath(path);
    this.forecast.onJump();
    if (pathChanged) this.ceval.onJump();
    const node = this.node;
    const splitSfen = node.sfen.split(' ');
    const config: SgConfig = {
      sfen: { board: splitSfen[0], hands: splitSfen[2] },
      lastDests: node.usi ? usiToSquareNames(node.usi) : undefined,
      checks: !!node.check,
      ...this.movableConfig(),
      drawable: {
        autoShapes: this.autoShapes(),
        squares: [],
      },
    };
    if (this.forecast.active ? this.forecast.phase() === 'stale' : this.replaying())
      this.shogiground.stop();
    else if (this.forecast.active) {
      this.shogiground.cancelPremove();
      this.shogiground.cancelPredrop();
    }
    const move = node.usi && parseUsi(node.usi);
    const capture =
      isForwardStep && move && this.shogiground.state.pieces.get(makeSquareName(move.to));
    this.shogiground.set(config);

    if (withSound && node.usi && isForwardStep) li.sound.move(!!capture);

    this.lionFirstMove = undefined;
    this.autoScroll();
    if (this.keyboardMove)
      this.keyboardMove.update({ sfen: node.sfen, lastSquare: this.nodeDest(node) });
    li.pubsub.emit('ply', node.ply);
  };

  replayEnabledByPref = (): boolean => {
    const d = this.data;
    return (
      d.pref.replay === prefs.replay.ALWAYS || (d.pref.replay === prefs.replay.SLOW && !d.clock)
    );
  };

  isLate = (): boolean =>
    this.replaying() && status.playing(this.data) && this.forecast.phase() !== 'live';

  playerAt = (position: Position): Player =>
    (this.flip as any) ^ ((position === 'top') as any) ? this.data.opponent : this.data.player;

  flipNow = (): void => {
    this.flip = !this.nvui && !this.flip;
    this.shogiground.set({
      orientation: ground.boardOrientation(this.data, this.flip),
    });
    this.redraw();
  };

  setTitle = (): void => title.set(this);

  sendUsiData = (data: any, meta: MoveMetadata = {}): void => {
    const socketOpts: SocketOpts = {
      ackable: true,
    };
    if (this.clock) {
      socketOpts.withLag = !this.shouldSendMoveTime || !this.clock.isRunning();
      if (meta.premade && this.shouldSendMoveTime) {
        this.clock.hardStopClock();
        socketOpts.millis = 0;
      } else {
        const moveMillis = this.clock.stopClock();
        if (moveMillis !== undefined && this.shouldSendMoveTime) {
          socketOpts.millis = moveMillis;
        }
      }
    }

    this.moveTimes.onSend();
    data.p = this.lastNode().ply;
    this.socket.send('usi', data, socketOpts);

    if (!status.prepaused(this.data))
      this.transientMove.register(this.clock?.times[this.data.player.color]);
    this.redraw();
  };

  sendUsi = (usi: Usi, meta: sg.MoveMetadata): void => {
    if (this.variations.enabled()) {
      this.variations.play(usi);
      return;
    }
    if (this.forecast.active || this.forecast.canStart()) {
      this.forecast.play(usi);
      return;
    }
    const socUsi: SocketUsi = {
      u: usi,
    };
    if (blur.get()) socUsi.b = 1;
    this.resign(false);
    if (this.data.pref.submitMove && !meta.premade) {
      this.usiToSubmit = socUsi;
      this.redraw();
      // https://github.com/WandererXII/lishogi/issues/939
      window.dispatchEvent(new Event('resize'));
    } else {
      this.sendUsiData(socUsi, meta);
    }
  };

  showYourMoveNotification = (): void => {
    const d = this.data;
    if (game.isPlayerTurn(d))
      notify(() => {
        let txt = i18n('yourTurn');
        const opponent = userTxt(d.opponent);
        if (this.node.ply < 1) txt = `${i18nFormat('xJoinedTheGame', opponent)}\n${txt}`;
        else {
          const last = this.lastNode();
          const prev = this.mainline[this.mainline.length - 2];
          if (prev && last.usi) {
            const moveNotation = makeNotation(prev.sfen, this.data.game.variant.key, last.usi);
            txt = `${opponent}\nplayed ${moveNotation}.\n${txt}`;
          }
        }
        return txt;
      });
    else if (this.isPlaying() && this.node.ply < 1)
      notify(() => {
        return i18nFormat('xJoinedTheGame', userTxt(d.opponent));
      });
  };

  playerByColor = (c: Color): Player =>
    this.data[c === this.data.player.color ? 'player' : 'opponent'];

  apiUsi = (o: ApiUsi): void => {
    const d = this.data;
    const lastNode = this.lastNode();

    // if we already somehow have this move ignore it
    if (lastNode.ply === o.ply && lastNode.usi === o.usi) return;

    const { forecast } = this;
    const premoving = forecast.active;

    // played from another tab while a move was staged here
    if (!premoving && (this.usiToSubmit || this.lionFirstMove)) {
      this.cancelMoveOrDrop();
      this.jump(this.path);
    }

    const playing = this.isPlaying();

    d.game.plies = o.ply;
    d.game.player = o.ply % 2 === 0 ? 'sente' : 'gote';
    const playedColor: Color = o.ply % 2 === 0 ? 'gote' : 'sente';
    const activeColor = d.player.color === d.game.player;
    const variant = d.game.variant.key;

    if (o.status) d.game.status = o.status;
    if (o.winner) d.game.winner = o.winner;
    this.setTitle();

    const move = parseUsi(o.usi)!;
    const keys = usiToSquareNames(o.usi);
    const node: Tree.Node = {
      id: scalashogiCharPair(move, variant),
      ply: lastNode.ply + 1,
      sfen: o.sfen,
      usi: o.usi,
      notation: makeNotation(lastNode.sfen, variant, o.usi, lastNode.usi),
      check: o.check,
      children: [],
    };
    const replaying = this.replaying() || premoving;
    const newPath = this.tree.addNode(node, this.gamePath())!;
    this.tree.promoteAt(newPath, false);
    this.mainline.push(this.tree.nodeAtPath(newPath));
    forecast.onGameMove(node);
    this.setPath(replaying ? this.path : newPath);
    d.usis.push(o.usi);
    this.moveTimes.onMove(o);

    if (premoving) {
      if (forecast.phase() === 'stale') {
        this.lionFirstMove = undefined;
        this.shogiground.setSquareHighlights([]);
        this.shogiground.stop();
      }
      if (playedColor !== d.player.color) li.sound.move();
    }

    if (!replaying) {
      if (isDrop(move)) {
        const capture = this.shogiground.state.pieces.get(keys[0]);
        const unpromotedRole =
          variant === 'kyotoshogi' && !handRoles(variant).includes(move.role)
            ? unpromote(variant)(move.role)
            : undefined; // unify this behaviour, somewhere we get piece already promoted, somwehere we get original piece with boolean promotion
        const piece = {
          role: unpromotedRole || move.role,
          color: playedColor,
        };
        // no need to drop the piece if it is already there - would play the sound again
        if (!capture || !samePiece(capture, piece))
          this.shogiground.drop(piece, keys[0], !!unpromotedRole);
      } else {
        // This block needs to be idempotent
        if (defined(move.midStep)) {
          const orig = keys[0];
          const midStep = keys[1];
          const dest = keys[2];
          if (orig !== dest) this.shogiground.move(orig, dest, move.promotion);
          else if (game.isPlayerTurn(d)) {
            const capture = this.shogiground.state.pieces.get(midStep);
            this.onMove(orig, dest, !!move.promotion, capture as Piece);
          }
          this.shogiground.state.pieces.delete(midStep);
        } else this.shogiground.move(keys[0], keys[1], move.promotion);
      }
      this.shogiground.set({
        sfen: {
          hands: o.sfen.split(' ')[2],
        },
        ...this.movableConfig(),
        lastDests: keys,
        checks: o.check,
        drawable: {
          squares: [],
        },
      });
      blur.onMove();
      li.pubsub.emit('ply', node.ply);
    }
    game.setOnGame(d, playedColor, true);
    if (o.clock) {
      this.shouldSendMoveTime = true;
      const oc = o.clock;
      const delay = playing && activeColor ? 0 : oc.lag || 1;
      if (this.clock) {
        this.clock.setClock(d, oc.sente, oc.gote, oc.sPer, oc.gPer, delay);
        this.clock.resetByoTicks();
      } else if (this.corresClock) this.corresClock.update(oc.sente, oc.gote);
    }
    if (this.data.expiration) {
      if (this.mainline.length > 2) this.data.expiration = undefined;
      else this.data.expiration.movedAt = Date.now();
    }
    this.redraw();
    if (playing && playedColor == d.player.color) {
      this.transientMove.clear();
      this.moveOn.next();
      cevalSub.publish(d, o);
    }
    if (premoving && game.isPlayerTurn(d)) this.showYourMoveNotification();
    else if (!replaying && playedColor != d.player.color) {
      setTimeout(() => {
        if (!this.shogiground.playPremove() && !this.shogiground.playPredrop()) {
          this.showYourMoveNotification();
        }
      }, 1);
    }
    this.autoScroll();
    this.onChange();
    if (this.keyboardMove && !premoving)
      this.keyboardMove.update({
        sfen: node.sfen,
        lastSquare: this.nodeDest(node),
      });
    speech.notation(node.notation, this.data.game.variant.key);
  };

  reload = (d: RoundData): void => {
    round.massage(d);
    const wasOver = this.isOver();
    const { ply } = this.node;
    const nbNodes = this.mainline.length;
    const premoving = this.forecast.active;
    const path = this.path;
    const premoveNodes = this.tree.getNodeList(path);
    const analysedTree = this.variations.exist() || this.ceval.instance ? this.tree : undefined;
    const gamePath = this.gamePath();
    this.tree = makeTree(round.buildTree(d));
    this.setPath(treePath.fromNodeList(gameNodes(this.tree.root)));
    if (this.mainline.length !== nbNodes) this.clock?.resetByoTicks();
    else if (!premoving) this.setPath(this.mainlinePathToPly(ply));
    // the reload URL doesn't say which TV the game is watched on
    d.tv ??= this.data.tv;
    d.userTv ??= this.data.userTv;
    this.data = d;
    this.moveTimes.load();
    if (premoving && this.forecast.enabled()) {
      this.path = path;
      this.forecast.load(premoveNodes);
      this.setPath(path);
    } else {
      this.forecast.clear();
      this.forecast.load();
    }
    if (analysedTree && game.replayable(d) && this.gamePath() === gamePath) {
      this.tree = analysedTree;
      this.setPath(path);
    }
    this.shouldSendMoveTime = false;
    this.cancelMoveOrDrop();
    this.lionFirstMove = undefined;
    if (this.clock)
      this.clock.setClock(d, d.clock!.sente, d.clock!.gote, d.clock!.sPeriods, d.clock!.gPeriods);
    this.setAtResult(this.isOver() && !this.replaying() && (this.atResult || !wasOver));
    if (this.corresClock && d.correspondence)
      this.corresClock.update(d.correspondence.sente, d.correspondence.gote);
    if (!this.replaying() || this.forecast.active || this.variations.enabled()) ground.reload(this);
    this.ceval.init();
    this.setTitle();
    this.moveOn.next();
    this.setQuietMode();
    this.initPlaying();
    this.redraw();
    this.autoScroll();
    this.onChange();
    this.setLoading(false);
    if (this.keyboardMove) {
      const node = this.forecast.active || this.variations.enabled() ? this.node : this.lastNode();
      this.keyboardMove.update({ sfen: node.sfen, lastSquare: this.nodeDest(node) });
    }
  };

  endWithData = (o: ApiEnd): void => {
    const d = this.data;
    d.game.winner = o.winner;
    d.game.status = o.status;
    d.game.boosted = o.boosted;
    d.game.illegalUsi = o.illegalUsi;
    d.expiration = undefined;

    this.transientMove.clear();
    this.setAutoShapes();
    this.forecast.clear();
    if (d.clock && o.clock) {
      d.clock.sente = o.clock.sc * 0.01;
      d.clock.gote = o.clock.gc * 0.01;
      d.clock.sPeriods = o.clock.sp;
      d.clock.gPeriods = o.clock.gp;
    }
    // an illegal move has to be reverted on the board
    this.userJump(this.gamePath(), o.status.name === 'illegalMove');
    this.setAtResult(true);
    // If losing/drawing on time but locally it is the opponent's turn, move did not reach server before the end
    if (
      o.status.id === status.ids.outoftime &&
      d.player.color !== o.winner &&
      this.shogiground.state.turnColor === d.opponent.color
    ) {
      this.reload(d);
    }
    this.shogiground.stop();
    if (this.variations.enabled()) {
      // the board may still show a move that didn't make it into the game
      ground.reload(this);
      this.keyboardMove?.update({
        sfen: this.node.sfen,
        lastSquare: this.nodeDest(this.node),
      });
    }
    this.ceval.init();
    this.impasseHelp = false;
    if (o.ratingDiff) {
      d.player.ratingDiff = o.ratingDiff[d.player.color];
      d.opponent.ratingDiff = o.ratingDiff[d.opponent.color];
    }
    const perf = d.player.user?.perfs[d.game.perf];
    if (perf && o.provisionals) perf.prov = o.provisionals[d.player.color];
    if (!d.player.spectator && d.game.plies > 1)
      li.sound.play(o.winner ? (d.player.color === o.winner ? 'victory' : 'defeat') : 'draw');
    // lets the final position be seen first
    if (!this.nvui && hasGameOverModal(d)) setTimeout(() => gameOverModal(this.data), 600);
    this.setTitle();
    this.moveOn.next();
    this.setQuietMode();
    this.setLoading(false);
    this.redraw();
    this.autoScroll();
    this.onChange();
    // fallback only: the channel switches 20-26 s after the last move and tvSelect reloads the page then
    if (d.tv) setTimeout(li.reload, 30000);
    speech.status(this);
  };

  challengeRematch = (): void => {
    this.challengeRematched = true;
    xhr.challengeRematch(this.data.game.id).then(
      () => {
        li.challengeApp?.open();
      },
      async err => {
        this.challengeRematched = false;
        this.redraw();
        // the body is empty when rate limited
        const error = err instanceof Response && (await err.json().catch(() => null))?.error;
        li.announce({ msg: error || i18n('failedToCreateRematch') });
      },
    );
  };

  private makeCorrespondenceClock = (): void => {
    if (this.data.correspondence && !this.corresClock)
      this.corresClock = makeCorresClock(this, this.data.correspondence, this.socket.outoftime);
  };

  private corresClockTick = (): void => {
    if (this.corresClock && game.playable(this.data)) {
      this.corresClock.tick(this.data.game.player);
      this.redraw();
    }
  };

  private setQuietMode = () => {
    const was = li.quietMode;
    const is = this.isPlaying();
    if (was !== is) {
      li.quietMode = is;
      document.body.classList.toggle('playing', is);
      document.body.classList.toggle(
        'no-select',
        is && !!this.clock && this.clock.millisOf(this.data.player.color) <= 3e5,
      );
    }
  };

  takebackYes = (): void => {
    this.socket.sendLoading('takeback-yes');
    this.shogiground.cancelPremove();
  };

  isConfirming = (action: ConfirmableAction): boolean => this.confirming?.action === action;

  // the duration matches the confirm-expiry animation in _icon.scss
  private withConfirm = (action: ConfirmableAction, f: () => void, force = false): void => {
    const confirmed = force || !this.data.pref.confirmResign || this.isConfirming(action);
    this.cancelConfirm();
    if (confirmed) f();
    else this.confirming = { action, timeout: setTimeout(this.cancelConfirm, 3000) };
    this.redraw();
  };

  private cancelConfirm = (): void => {
    if (!this.confirming) return;
    clearTimeout(this.confirming.timeout);
    this.confirming = undefined;
    this.redraw();
  };

  abort = (): void => this.withConfirm('abort', () => this.socket.sendLoading('abort'));

  resign = (v: boolean, force = false): void => {
    if (v) this.withConfirm('resign', () => this.socket.sendLoading('resign'), force);
    else this.cancelConfirm();
  };

  goBerserk = (): void => {
    this.socket.berserk();
    li.sound.play('berserk');
  };

  setBerserk = (color: Color): void => {
    if (this.clock) this.clock.setBerserk(color);
    if (this.goneBerserk[color]) return;
    this.goneBerserk[color] = true;
    if (color !== this.data.player.color) li.sound.play('berserk');
    this.redraw();
  };

  setLoading = (v: boolean, duration = 1500, f: (() => any) | undefined = undefined): void => {
    clearTimeout(this.loadingTimeout);
    if (v) {
      this.loading = true;
      this.loadingTimeout = setTimeout(() => {
        this.loading = false;
        this.redraw();
        f?.();
      }, duration);
      this.redraw();
    } else if (this.loading) {
      this.loading = false;
      this.redraw();
    }
  };

  private redirectingTimeout: Timeout | undefined = undefined;
  setRedirecting = (): void => {
    this.redirecting = true;
    clearTimeout(this.redirectingTimeout);
    this.redirectingTimeout = setTimeout(() => {
      this.redirecting = false;
      this.redraw();
    }, 2500);
    this.redraw();
  };

  submitUsi = (v: boolean): void => {
    const toSubmit = this.usiToSubmit;
    if (v && this.usiToSubmit) this.sendUsiData(this.usiToSubmit);
    else this.jump(this.path);
    this.cancelMoveOrDrop();
    if (toSubmit) this.setLoading(true, 300, this.autoScroll);
  };

  cancelMoveOrDrop = (): void => {
    this.usiToSubmit = undefined;
  };

  private onChange = () => {
    if (this.opts.onChange) setTimeout(() => this.opts.onChange(this.data), 150);
  };

  private goneTick: Timeout | undefined;
  setGone = (gone: number | boolean): void => {
    game.setGone(this.data, this.data.opponent.color, gone);
    clearTimeout(this.goneTick);
    if (Number(gone) > 1)
      this.goneTick = setTimeout(() => {
        const g = Number(this.opponentGone());
        if (g > 1) this.setGone(g - 1);
      }, 1000);
    this.redraw();
  };

  opponentGone = (): number | boolean => {
    const d = this.data;
    return (
      d.opponent.gone !== false && !game.isPlayerTurn(d) && game.resignable(d) && d.opponent.gone
    );
  };

  showDrawButton = (): boolean => {
    return this.data.game.variant.key === 'chushogi';
  };

  canOfferDraw = (): boolean => {
    const lastOffer = this.data.player.lastDrawOffer;
    return game.drawable(this.data) && (!lastOffer || lastOffer < this.data.game.plies - 20);
  };

  offerDraw = (v: boolean): void => {
    if (v && this.canOfferDraw()) this.withConfirm('draw', this.doOfferDraw);
  };

  private doOfferDraw = () => {
    this.socket.sendLoading('draw-yes', null);
  };

  showPauseButton = (): boolean => {
    return (
      this.data.game.variant.key === 'chushogi' &&
      !!this.data.opponent.user &&
      !!document.body.dataset.user &&
      ((this.data.clock?.initial || 0) >= 60 * 15 || (this.data.clock?.byoyomi || 0) >= 30)
    );
  };

  canOfferPause = (): boolean => {
    return (
      game.pausable(this.data) &&
      (!this.lastPauseOfferAtTime || Date.now() - this.lastPauseOfferAtTime > 10 * 60 * 1000)
    );
  };

  offerPause = (): void => {
    if (this.canOfferPause()) this.withConfirm('pause', this.doOfferPause);
  };

  private doOfferPause = () => {
    this.lastPauseOfferAtTime = Date.now();
    this.socket.sendLoading('pause-yes', null);
  };

  showImpasseButton = (): boolean => {
    return !this.showDrawButton();
  };

  private setKeyboardMove = () => {
    if (this.data.pref.keyboardMove && this.data.game.variant.key !== 'chushogi') {
      this.keyboardMove = makeKeyboardMove(this, {
        sfen: this.node.sfen,
        lastSquare: this.nodeDest(this.node),
      });
      requestAnimationFrame(() => this.redraw());
    }
  };

  private nodeDest = (node: Tree.Node): Square | undefined => {
    if (node.usi) return parseUsi(node.usi)?.to;
    else return;
  };

  private versionCheckTimeout?: Timeout;
  private versionCheck = () => {
    clearTimeout(this.versionCheckTimeout);

    if (status.finished(this.data)) return;

    const socketVersionTime = wsLastVersionTime();
    if (
      wsIsReady() &&
      defined(socketVersionTime) &&
      performance.now() - socketVersionTime > 35000
    ) {
      this.socket.versionCheck();
    }

    this.versionCheckTimeout = setTimeout(this.versionCheck, 10000);
  };

  private playInitSound = (first?: boolean) => {
    if (this.isPlaying() && this.mainline.length <= 2 && !this.isSimulHost()) {
      if (first || !this.wasFocused) li.sound.play('generic-notify');
      if (!this.wasFocused) setTimeout(this.playInitSound, 5000);
    }
  };

  // on page load, or on resumption if the page was opened while adjourned
  private playingInitiated = false;
  private initPlaying = () => {
    if (this.playingInitiated || !this.isPlaying()) return;
    this.playingInitiated = true;
    const d = this.data;
    if (!d.simul) blur.init(this.mainline.length > 2);

    title.init();
    this.setTitle();

    window.addEventListener('beforeunload', e => {
      const d = this.data;
      if (
        window.lishogi.properReload ||
        this.nvui ||
        !game.playable(d) ||
        !d.clock ||
        game.hasAi(d) ||
        this.isSimulHost()
      )
        return;
      this.socket.send('bye2');
      const msg = i18n('thereIsAGameInProgress');
      (e || window.event).returnValue = msg;
      return msg;
    });

    if (!this.nvui && d.pref.submitMove) {
      window.lishogi.mousetrap.bind('esc', () => {
        this.submitUsi(false);
        this.shogiground.cancelMoveOrDrop();
      });
      window.lishogi.mousetrap.bind('return', (e: KeyboardEvent) => {
        if (!(e.target as Element).closest('a, button, summary, [role="button"]'))
          this.submitUsi(true);
      });
    }
    cevalSub.subscribe(this);
  };

  private delayedInit = () => {
    this.playInitSound(true);

    requestIdleCallbackWithFallback(() => {
      this.initPlaying();

      if (!this.nvui) keyboard.init(this);

      speech.setup(this);

      this.onChange();
    });
  };
}
