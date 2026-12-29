import cevalCtrl from 'ceval/ctrl';
import { makePractice, type PracticeCtrl } from 'ceval/practice';
import { cevalRestarter } from 'ceval/restarter';
import type { CevalCtrl } from 'ceval/types';
import { prop, requestIdleCallbackWithFallback } from 'common/common';
import { defer } from 'common/defer';
import { storedProp } from 'common/storage';
import throttle from 'common/throttle';
import { type KeyboardMove, ctrl as makeKeyboardMove } from 'keyboard-move';
import { plyColor } from 'shogi/common';
import { isImpasse as impasse } from 'shogi/impasse';
import { makeNotationWithPosition } from 'shogi/notation';
import { Shogiground } from 'shogiground';
import type { Config as SgConfig } from 'shogiground/config';
import {
  scalashogiCharPair,
  shogigroundDropDests,
  shogigroundMoveDests,
  usiToSquareNames,
} from 'shogiops/compat';
import type { Shogi } from 'shogiops/position/rules/shogi';
import { makeSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop, Outcome, Piece, Role } from 'shogiops/types';
import { makeUsi, parseSquareName, parseUsi } from 'shogiops/util';
import { type TreeWrapper, build as treeBuild, ops as treeOps, path as treePath } from 'tree';
import { last } from 'tree/ops';
import { fromNodeList } from 'tree/path';
import computeAutoShapes from './auto-shape';
import type {
  Controller,
  Menu,
  MoveTest,
  PuzzleData,
  PuzzleOpts,
  RoundThemes,
  ThemeKey,
  Vm,
} from './interfaces';
import keyboard from './keyboard';
import moveTest from './move-test';
import { mergeSolution, sfenToTree, usiToTree } from './move-tree';
import PuzzleSession from './session';
import * as speech from './speech';
import * as xhr from './xhr';

export default function (opts: PuzzleOpts, redraw: Redraw): Controller {
  const vm = {} as Vm;
  let data: PuzzleData;
  let tree: TreeWrapper;
  let ceval: CevalCtrl;
  let practice: PracticeCtrl | undefined;
  const autoNext = storedProp('puzzle.autoNext', false);
  const shogiground = Shogiground();
  const threatMode = prop(false);
  const menu: Menu = { open: false, impasse: false };
  const session = new PuzzleSession(opts.data.theme.key, opts.data.user?.id);

  vm.showComputer = () => vm.mode === 'view';

  function setPath(path: Tree.Path): void {
    vm.path = path;
    vm.nodeList = tree.getNodeList(path);
    vm.node = treeOps.last(vm.nodeList)!;
    vm.mainline = treeOps.mainlineNodeList(tree.root);
  }

  let keyboardMove: KeyboardMove | undefined;
  // resolves to whether the server stored this puzzle's result
  let completion: Promise<boolean> = Promise.resolve(false);
  let voting = false;
  // decided once on solving, not by later preference changes
  let autoNexting = false;

  // cleared when the next puzzle starts
  let puzzleTimers: Timeout[] = [];
  function puzzleTimeout(f: () => void, ms: number): Timeout {
    const t = setTimeout(f, ms);
    puzzleTimers.push(t);
    return t;
  }
  let revertTimer: Timeout | undefined;

  function initiate(fromData: PuzzleData): void {
    cancelPlayback();
    puzzleTimers.forEach(clearTimeout);
    puzzleTimers = [];
    data = fromData;
    tree = data.game.moves
      ? treeBuild(usiToTree(data.game.moves.split(' ')))
      : treeBuild(sfenToTree(data.game.sfen!));
    const initialPath = treePath.fromNodeList(treeOps.mainlineNodeList(tree.root));
    vm.mode = 'play';
    vm.next = defer();
    vm.round = undefined;
    vm.resultSent = false;
    menu.open = menu.impasse = false;
    completion = Promise.resolve(false);
    voting = false;
    autoNexting = false;
    vm.lastFeedback = 'init';
    vm.initialPath = initialPath;
    vm.initialNode = tree.nodeAtPath(initialPath);
    vm.pov = plyColor(vm.initialNode.ply);
    vm.reported = false;

    const startPath = treePath.init(initialPath);
    setPath(startPath);
    if (data.game.id)
      puzzleTimeout(() => {
        if (vm.path !== startPath) return;
        jump(initialPath);
        redraw();
      }, 500);

    // just to delay button display
    vm.canViewSolution = false;
    puzzleTimeout(() => {
      vm.canViewSolution = true;
      redraw();
    }, 4000);

    shogiground.setAutoShapes([]);
    shogiground.setShapes([]);
    shogiground.set(makeSgOpts());

    if (opts.pref.keyboardMove) instanciateKeyboard();
    instanciateCeval();
  }

  function position(node: Tree.Node = vm.node): Shogi {
    return parseSfen('standard', node.sfen, false).unwrap();
  }

  function makeSgOpts(): SgConfig {
    const node = vm.node;
    const color = plyColor(node.ply);
    const pos = position();
    const dests = shogigroundMoveDests(pos);
    const dropDests = shogigroundDropDests(pos);
    const nextNode = vm.node.children[0];
    const canMove =
      vm.mode === 'view' || (color === vm.pov && (!nextNode || nextNode.puzzle == 'fail'));
    const splitSfen = node.sfen.split(' ');
    const config: SgConfig = {
      sfen: {
        board: splitSfen[0],
        hands: splitSfen[2],
      },
      orientation: vm.pov,
      turnColor: color,
      activeColor: canMove && (dests.size > 0 || dropDests.size > 0) ? color : undefined,
      movable: {
        dests: canMove ? dests : new Map(),
      },
      droppable: {
        dests: canMove ? dropDests : new Map(),
      },
      premovable: {
        enabled: false,
      },
      predroppable: {
        enabled: false,
      },
      checks: pos.isCheck(),
      lastDests: node.usi ? usiToSquareNames(node.usi) : undefined,
    };
    if (node.ply >= vm.initialNode.ply) {
      if (vm.mode !== 'view' && color !== vm.pov && !nextNode) {
        config.activeColor = vm.pov;
        config.premovable!.enabled = true;
      }
    }
    if (practice && color !== vm.pov) {
      config.activeColor = vm.pov;
      config.movable!.dests = new Map();
      config.droppable!.dests = new Map();
      config.premovable!.enabled = true;
      config.predroppable!.enabled = true;
    }
    return config;
  }

  function userMove(orig: Key, dest: Key, prom: boolean): void {
    playUserMove(orig, dest, prom);
  }

  function userDrop(piece: Piece, dest: Key): void {
    playUserDrop(piece, dest);
  }

  function playUsi(usi: Usi): void {
    sendMoveOrDrop(parseUsi(usi)!);
  }

  let playback: number[] = [];
  function cancelPlayback(): void {
    playback.forEach(clearTimeout);
    playback = [];
  }

  function playUsiList(usiList: Usi[]): void {
    const delay = 300;
    cancelPlayback();
    let path = vm.path;
    playback = usiList.map((usi, i) =>
      setTimeout(() => {
        if (vm.path !== path) return cancelPlayback();
        playUsi(usi);
        path = vm.path;
      }, i * delay),
    );
  }

  function playUserMove(orig: Key, dest: Key, promotion: boolean): void {
    sendMoveOrDrop({
      from: parseSquareName(orig)!,
      to: parseSquareName(dest)!,
      promotion,
    });
  }

  function playUserDrop(piece: Piece, dest: Key): void {
    sendMoveOrDrop({
      role: piece.role as Role,
      to: parseSquareName(dest)!,
    });
  }

  function sendMoveOrDrop(md: MoveOrDrop): void {
    practice?.onUserMove();
    sendMoveOrDropAt(vm.path, position(), md);
  }

  function sendMoveOrDropAt(path: Tree.Path, pos: Shogi, md: MoveOrDrop): void {
    const parent = tree.nodeAtPath(path);
    const lastUsi = parent.usi ? parseUsi(parent.usi) : undefined;
    const capture = pos.board.pieceAt(md.to);
    const notationMove = makeNotationWithPosition(pos, md, lastUsi);
    pos = pos.play(md);
    addNode(
      {
        ply: parent.ply + 1,
        sfen: makeSfen(pos),
        id: scalashogiCharPair(md, 'standard'),
        usi: makeUsi(md),
        notation: notationMove,
        check: pos.isCheck(),
        capture: !!capture,
        children: [],
      },
      path,
    );
  }

  function addNode(node: Tree.Node, path: Tree.Path): void {
    const newPath = tree.addNode(node, path)!;
    jump(newPath);
    shogiground.playPremove();

    const progress = moveTest(vm, data.puzzle);
    if (progress) applyProgress(progress);
    reorderChildren(path);
    vm.mainline = treeOps.mainlineNodeList(tree.root);
    redraw();
    if (progress === 'fail') speech.failure();
    else speech.node(node, false);
  }

  function reorderChildren(path: Tree.Path, recursive?: boolean): void {
    const node = tree.nodeAtPath(path);
    node.children.sort((c1, _) => {
      const p = c1.puzzle;
      if (p == 'fail') return 1;
      if (p == 'good' || p == 'win') return -1;
      return 0;
    });
    if (recursive)
      node.children.forEach(child => {
        reorderChildren(path + child.id, true);
      });
  }

  function revertUserMove(): void {
    revertTimer = puzzleTimeout(() => {
      shogiground.cancelPremove();
      userJump(treePath.init(vm.path));
      redraw();
    }, 100);
  }

  function applyProgress(progress: 'fail' | 'win' | MoveTest): void {
    if (progress === 'fail') {
      vm.lastFeedback = 'fail';
      revertUserMove();
      if (vm.mode === 'play') {
        vm.canViewSolution = true;
        vm.mode = 'try';
        sendResult(false);
      }
    } else if (progress == 'win') {
      vm.lastFeedback = 'win';
      if (vm.mode != 'view') {
        const sent = vm.mode == 'play' ? sendResult(true) : Promise.resolve(true);
        vm.mode = 'view';
        shogiground.set(makeSgOpts());
        updateKeyboard();
        autoNexting = autoNext();
        sent.then(ok => {
          if (autoNexting && ok) nextPuzzle();
          else {
            autoNexting = false;
            startCeval();
            redraw();
          }
        });
      }
    } else if (progress) {
      vm.lastFeedback = 'good';
      puzzleTimeout(
        () => {
          const pos = parseSfen('standard', progress.sfen, false).unwrap() as Shogi;
          sendMoveOrDropAt(progress.path, pos, progress.move);
        },
        opts.pref.animation.duration * (autoNext() ? 1 : 1.5),
      );
    }
  }

  function sendResult(win: boolean): Promise<boolean> {
    if (vm.resultSent) return completion;
    vm.resultSent = true;
    vm.result = win ? 'win' : 'fail';
    session.complete(data.puzzle.id, win);
    const failed = (err?: unknown): boolean => {
      console.warn('puzzle completion failed', err);
      // not retried: the result may already be stored, nextPuzzle reloads instead
      vm.next.reject('completion failed');
      vm.next.promise.catch(() => {});
      redraw();
      return false;
    };
    completion = xhr.complete(data.puzzle.id, data.theme.key, win, data.replay).then(res => {
      if (!res) return failed();
      const next = res.next && 'game' in res.next ? res.next : undefined;
      if (data.user && res.round) {
        if (next?.user) {
          data.user.rating = next.user.rating;
          data.user.provisional = next.user.provisional;
        } else data.user.rating += res.round.ratingDiff;
        vm.round = res.round;
        session.setRatingDiff(data.puzzle.id, res.round.ratingDiff);
      }
      if (win) speech.success();
      if (next) vm.next.resolve(next);
      else {
        vm.next.reject(res.replayComplete ? 'replay complete' : 'no puzzle');
        vm.next.promise.catch(() => {}); // handled in nextPuzzle
      }
      redraw();
      return true;
    }, failed);
    return completion;
  }

  function nextPuzzle(): void {
    if (practice) togglePractice();
    ceval.stop();
    vm.next.promise
      .then(initiate)
      .then(redraw)
      .catch(err => (err === 'completion failed' ? window.lishogi.reload() : redirectAway()));

    if (!data.replay) {
      const path = `/training/${data.theme.key}`;
      if (location.pathname != path) history.replaceState(null, '', path);
    }
  }

  function redirectAway() {
    if (data.replay) window.lishogi.redirect(`/training/dashboard/${data.replay.days}`);
    else window.lishogi.redirect('/training/themes');
  }

  function instanciateKeyboard(): void {
    const lastMove = vm.node.usi ? parseUsi(vm.node.usi) : undefined;

    if (!keyboardMove) {
      keyboardMove = makeKeyboardMove(
        {
          data: {
            game: { variant: { key: 'standard' } },
            player: { color: vm.pov },
          },
          shogiground,
          redraw: redraw,
          userJumpPlyDelta,
          // ignored during play and retry, so a mistake can't trigger them
          next: () => vm.mode === 'view' && nextPuzzle(),
          vote: (v: boolean) => vm.mode === 'view' && vote(v),
        },
        { sfen: vm.node.sfen, lastSquare: lastMove?.to },
      );
      requestAnimationFrame(() => redraw());
    } else updateKeyboard();
  }

  function updateKeyboard(): void {
    if (!keyboardMove) return;
    const lastMove = vm.node.usi ? parseUsi(vm.node.usi) : undefined;
    keyboardMove.update({ sfen: vm.node.sfen, lastSquare: lastMove?.to });
  }

  function instanciateCeval(): void {
    if (ceval) ceval.destroy();
    ceval = cevalCtrl({
      redraw,
      storageKeyPrefix: 'puzzle',
      multiPvDefault: 3,
      variant: {
        name: 'Standard',
        key: 'standard',
      },
      initialSfen: data.game.sfen,
      possible: true,
      emit: (ev, work) => {
        tree.updateAt(work.path, node => {
          if (work.threatMode) {
            const threat = ev as Tree.LocalEval;
            if (
              !node.threat ||
              node.threat.depth <= threat.depth ||
              node.threat.maxDepth < threat.maxDepth
            )
              node.threat = threat;
          } else if (
            !node.ceval ||
            node.ceval.depth <= ev.depth ||
            node.ceval.maxDepth! < ev.maxDepth!
          )
            node.ceval = ev;
        });
        // outside of the update, practice may play a move
        if (work.path === vm.path) {
          setAutoShapes();
          if (!work.threatMode) practice?.onCeval();
          redraw();
        }
      },
      setAutoShapes,
      clearEvals: () => tree.removeCeval(),
      startCeval,
      ongoing: false,
      getNode: () => vm.node,
      getOrientation: () => shogiground.state.orientation,
      currentEvals: () => ({ client: vm.node.ceval }),
      nextNodeBest,
      outcome,
      isImpasse,
      showComputer: vm.showComputer,
      showEvalGauge,
      threatMode,
      disableThreatMode: () => !!practice,
      toggleThreatMode,
      toggleCeval,
      playUsiList,
    });
  }

  function setAutoShapes(): void {
    shogiground.setAutoShapes(
      computeAutoShapes({
        vm: vm,
        ceval: ceval,
        practice,
        ground: shogiground,
        threatMode: threatMode(),
      }),
    );
  }

  function canUseCeval(): boolean {
    return vm.showComputer() && !vm.node.fourfold && !outcome();
  }

  function startCeval(): void {
    if (ceval.enabled() && canUseCeval()) doStartCeval();
  }

  const doStartCeval = throttle(800, () => {
    // may run late, after leaving review or on the next puzzle
    if (ceval.enabled() && canUseCeval()) ceval.start(vm.path, vm.nodeList, threatMode());
  });

  function nextNodeBest() {
    return treeOps.withMainlineChild(vm.node, n => (n.eval ? n.eval.best : undefined));
  }

  function showEvalGauge(): boolean {
    return vm.showComputer() && ceval.showGauge() && ceval.enabled();
  }

  function getCeval() {
    return ceval;
  }

  function toggleCeval(): void {
    if (!vm.showComputer() || ceval.technology === 'none') return;
    ceval.toggle();
    setAutoShapes();
    startCeval();
    if (!ceval.enabled()) {
      threatMode(false);
      if (practice) togglePractice();
    }
    vm.autoScrollRequested = true;
    redraw();
  }

  function toggleThreatMode(): void {
    if (!vm.showComputer() || vm.node.check) return;
    if (!ceval.enabled()) ceval.toggle();
    if (!ceval.enabled()) return;
    threatMode(!threatMode());
    if (threatMode() && practice) togglePractice();
    setAutoShapes();
    startCeval();
    redraw();
  }

  function canPractice(): boolean {
    return vm.mode === 'view' && ceval.technology !== 'none';
  }

  function togglePractice(): void {
    cancelPlayback();
    if (practice) {
      practice.destroy();
      practice = undefined;
      if (ceval.enabled()) toggleCeval();
    } else if (canPractice())
      practice = makePractice({
        getVariant: () => 'standard',
        isHandicap: () => false,
        getNodeList: () => vm.nodeList,
        getColor: () => vm.pov,
        outcome: node => position(node).outcome(),
        ensureCevalRunning: () => {
          if (!ceval.enabled()) toggleCeval();
          if (threatMode()) toggleThreatMode();
        },
        playUsi,
        jump,
        setAutoShapes,
        redraw,
      });
    shogiground.set(makeSgOpts());
    setAutoShapes();
    redraw();
  }

  function outcome(): Outcome | undefined {
    return position().outcome();
  }

  function isImpasse(): boolean {
    return impasse('standard', vm.node.sfen, data.game.sfen);
  }

  function jump(path: Tree.Path): void {
    const pathChanged = path !== vm.path;
    const isForwardStep = pathChanged && path.length === vm.path.length + 2;
    setPath(path);
    shogiground.set(makeSgOpts());
    if (pathChanged) {
      if (isForwardStep) window.lishogi.sound.move(vm.node.capture);
      threatMode(false);
      ceval.stop();
      startCeval();
      setAutoShapes();
    }
    vm.autoScrollRequested = true;
    updateKeyboard();
    if (pathChanged) practice?.onJump();
  }

  function userJump(path: Tree.Path): void {
    if (tree.nodeAtPath(path)?.puzzle == 'fail' && vm.mode != 'view') return;
    shogiground.selectSquare(null);
    const prev = vm.path;
    practice?.preUserJump(prev, path);
    jump(path);
    practice?.postUserJump(prev, path);
    if (path) speech.node(vm.node, true);
  }

  function deleteNode(path: Tree.Path): void {
    tree.deleteNodeAt(path);
    jump(treePath.contains(vm.path, path) ? treePath.init(path) : vm.path);
    redraw();
  }

  function setLocalGlyphs(glyphs: Tree.Glyph[], path: Tree.Path): void {
    tree.setLocalGlyphsAt(glyphs, path);
    if (path === vm.path) setAutoShapes();
  }

  function userJumpPlyDelta(plyDelta: Ply) {
    // ensure we are jumping to a valid ply
    let maxValidIndex = vm.mainline.length - 1;
    if (last(vm.mainline)?.puzzle == 'fail' && vm.mode != 'view') maxValidIndex -= 1;
    const index = vm.node.ply - vm.mainline[0].ply + plyDelta;
    const newIndex = Math.min(Math.max(index, 0), maxValidIndex);
    userJump(fromNodeList(vm.mainline.slice(0, newIndex + 1)));
  }

  function viewSolution(): void {
    sendResult(false);
    vm.mode = 'view';
    clearTimeout(revertTimer);
    if (vm.node.puzzle === 'fail') setPath(treePath.init(vm.path));
    mergeSolution(tree, vm.initialPath, data.puzzle.solution, vm.pov);
    reorderChildren(vm.initialPath, true);

    // try and play the solution next move
    const next = vm.node.children[0];
    if (next && next.puzzle === 'good') userJump(vm.path + next.id);
    else {
      const mainline = treeOps.mainlineNodeList(tree.root);
      const firstGoodPath = treeOps.takePathWhile(mainline, node => node.puzzle != 'good');
      if (firstGoodPath) userJump(firstGoodPath + tree.nodeAtPath(firstGoodPath).children[0].id);
    }

    vm.autoScrollRequested = true;
    vm.voteDisabled = true;
    redraw();
    startCeval();
    setTimeout(() => {
      vm.voteDisabled = false;
      redraw();
    }, 500);
  }

  const vote = (v: boolean) => {
    if (vm.voteDisabled || voting) return;
    voting = true;
    const id = data.puzzle.id;
    completion
      .then(stored => (stored && data.user && !data.casual ? xhr.vote(id, v) : undefined))
      .then(
        () => {
          if (id === data.puzzle.id) nextPuzzle();
        },
        err => {
          if (id !== data.puzzle.id) return;
          voting = false;
          alert(err instanceof Response ? `${err.statusText} - ${err.status}` : String(err));
        },
      );
  };

  const voteTheme = (theme: ThemeKey, v: boolean) => {
    if (vm.round && !data.casual) {
      vm.round.themes = vm.round.themes || ({} as RoundThemes);
      const themes = vm.round.themes;
      const prev = themes[theme];
      const sent = v === prev ? undefined : v;
      if (sent !== undefined && (v || data.puzzle.themes.includes(theme))) themes[theme] = v;
      else delete themes[theme];
      const shown = themes[theme];
      xhr.voteTheme(data.puzzle.id, theme, sent).catch(err => {
        // revert unless a later click already changed it
        if (themes[theme] !== shown) return;
        if (prev === undefined) delete themes[theme];
        else themes[theme] = prev;
        redraw();
        alert(err instanceof Response ? `${err.statusText} - ${err.status}` : String(err));
      });
      redraw();
    }
  };
  initiate(opts.data);
  cevalRestarter(() => {
    if (ceval.enabled()) toggleCeval();
  });

  function playBestMove(): void {
    const usi = vm.node.ceval?.pvs[0].moves[0];
    if (usi) playUsi(usi);
  }

  keyboard({
    vm,
    userJump,
    getCeval,
    toggleCeval,
    toggleThreatMode,
    redraw,
    playBestMove,
  });

  // If the page loads while being hidden (like when changing settings),
  // shogiground is not displayed, and the first move is not fully applied.
  // Make sure shogiground is fully shown when the page goes back to being visible.
  document.addEventListener('visibilitychange', () =>
    requestIdleCallbackWithFallback(() => jump(vm.path)),
  );

  speech.setup();

  window.lishogi.pubsub.on('zen', () => {
    const zen = document.body.classList.toggle('zen');
    window.dispatchEvent(new Event('resize'));
    xhr.setZen(zen);
  });
  document.body.classList.add('playing'); // for zen
  document
    .getElementById('zentog')
    ?.addEventListener('click', () => window.lishogi.pubsub.emit('zen'));

  return {
    vm,
    getData() {
      return data;
    },
    getTree() {
      return tree;
    },
    deleteNode,
    setLocalGlyphs,
    shogiground,
    makeSgOpts,
    keyboardMove,
    userJump,
    viewSolution,
    nextPuzzle,
    vote,
    voteTheme,
    getCeval,
    pref: opts.pref,
    difficulty: opts.difficulty,
    curator: !!opts.curator,
    autoNext,
    autoNexting: () => autoNexting,
    toggleCeval,
    toggleThreatMode,
    practice: () => practice,
    canPractice,
    togglePractice,
    userMove,
    userDrop,
    showEvalGauge,
    showComputer: vm.showComputer,
    redraw,
    playBestMove,
    session,
    menu,
    allThemes: opts.themes && {
      dynamic: opts.themes.dynamic.split(' ') as ThemeKey[],
      static: new Set(opts.themes.static.split(' ') as ThemeKey[]),
    },
  };
}
