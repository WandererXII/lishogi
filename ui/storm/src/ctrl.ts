import { prop } from 'common/common';
import { Clock } from 'puz/clock';
import { Combo } from 'puz/combo';
import CurrentPuzzle from 'puz/current';
import type { Run } from 'puz/interfaces';
import { makeSgOpts } from 'puz/run';
import sign from 'puz/sign';
import { getNow } from 'puz/util';
import { Shogiground } from 'shogiground';
import type { Api as SgApi } from 'shogiground/api';
import { pieceForcePromote } from 'shogiops/position/util';
import type { MoveOrDrop, Piece, Result, Role } from 'shogiops/types';
import { isDrop, isMove, makeUsi, parseSquareName, parseUsi } from 'shogiops/util';
import config from './config';
import type { StormData, StormOpts, StormPrefs, StormRecap, StormVm } from './interfaces';
import * as xhr from './xhr';

export default class StormCtrl {
  private data: StormData;
  redraw: () => void;
  pref: StormPrefs;
  run: Run;
  vm: StormVm;
  shogiground: SgApi;
  private signing?: Promise<unknown>;
  private savedMsg = window.lishogi.storage.make('storm.saved');

  constructor(opts: StormOpts, redraw: () => void) {
    this.data = opts.data;
    this.pref = opts.pref;
    this.redraw = redraw;
    this.shogiground = Shogiground();
    this.run = {
      moves: 0,
      errors: 0,
      current: new CurrentPuzzle(0, this.data.puzzles[0]),
      clock: new Clock(config),
      history: [],
      combo: new Combo(config),
      modifier: {
        moveAt: 0,
      },
    };
    this.vm = {
      signed: prop<string | undefined>(undefined),
      lateStart: false,
      filterFailed: false,
      filterSlow: false,
    };
    this.checkDupTab();
    this.listenOtherTabSaves();
    setTimeout(this.hotkeys, 1000);
    if (this.data.key)
      setTimeout(() => {
        this.signing = sign(this.data.key!).then(this.vm.signed);
      }, 1000 * 40);
    setTimeout(() => {
      if (!this.run.clock.startAt) {
        this.vm.lateStart = true;
        this.unbindHotkeys();
        this.redraw();
      }
    }, config.timeToStart + 1000);
  }

  // only a started, not yet ended run can end
  private canEnd = (): boolean => !!this.run.clock.startAt && !this.run.endAt;

  end = (): void => {
    if (!this.canEnd()) return;
    this.run.history.reverse();
    this.run.endAt = getNow();
    this.unbindHotkeys();
    this.redraw();
    window.lishogi.sound.play('storm/end', 'misc');
    // a signature already on its way is worth a short wait
    const signed = this.vm.signed()
      ? undefined
      : this.signing && Promise.race([this.signing, new Promise(r => setTimeout(r, 3000))]);
    Promise.resolve(signed)
      .then(() => xhr.record(this.runStats(), this.data.notAnExploit))
      .then(
        res => {
          this.vm.response = res;
          if (res.saved) this.savedMsg.fire('1');
        },
        () => {
          this.vm.saveFailed = true;
        },
      )
      .then(this.redraw);
    this.redrawSlow();
  };

  endNow = (): void => {
    if (!this.canEnd()) return;
    this.pushToHistory(false);
    this.end();
  };

  userMove = (orig: Key, dest: Key, prom: boolean): void => {
    this.playUserMove(orig, dest, prom);
  };

  userDrop = (piece: Piece, dest: Key): void => {
    const move = {
      role: piece.role,
      to: parseSquareName(dest)!,
    };
    this.finishMoveOrDrop(move);
  };

  playUserMove = (orig: Key, dest: Key, promotion?: boolean): void => {
    const move = {
      from: parseSquareName(orig)!,
      to: parseSquareName(dest)!,
      promotion: !!promotion,
    };
    this.finishMoveOrDrop(move);
  };

  private finishMoveOrDrop(md: MoveOrDrop) {
    if (this.run.endAt) return;
    this.run.clock.start();
    if (this.run.clock.flag()) {
      this.endNow();
      return;
    }
    this.run.moves++;

    const puzzle = this.run.current;
    let pos = puzzle.position();
    const usi = makeUsi(md);

    let captureSound = pos.board.occupied.has(md.to);

    // read before playing: play empties md.from and flips the turn
    const turn = pos.turn;
    const role = isMove(md) ? pos.board.roleAt(md.from) : undefined;

    pos = pos.play(md);

    const outcome = pos.outcome()?.result;
    const winResult: Result[] = ['checkmate', 'stalemate'];
    const terminalWin = !!outcome && winResult.includes(outcome);

    if (
      terminalWin ||
      usi == puzzle.expectedMove() ||
      (!isDrop(md) && this.isSameMove(usi, puzzle.expectedMove(), turn, role))
    ) {
      puzzle.moveIndex++;
      this.run.combo.inc();
      this.run.modifier.moveAt = getNow();
      const bonus = this.run.combo.bonus();
      if (bonus) {
        this.run.modifier.bonus = bonus;
        this.run.clock.addSeconds(bonus.seconds);
      }
      if (terminalWin || puzzle.isOver()) {
        this.pushToHistory(true);
        if (!this.incPuzzle()) this.end();
      } else {
        captureSound =
          captureSound || pos.board.occupied.has(parseUsi(puzzle.line[puzzle.moveIndex])!.to);
        puzzle.moveIndex++;
      }
      window.lishogi.sound.move(captureSound);
    } else {
      window.lishogi.sound.play('storm/wrong', 'misc');
      this.pushToHistory(false);
      this.run.errors++;
      this.run.combo.reset();
      this.run.clock.addSeconds(-config.clock.malus);
      this.run.modifier.malus = {
        seconds: config.clock.malus,
        at: getNow(),
      };

      if (this.run.clock.flag()) this.end();
      else if (!this.incPuzzle()) this.end();
    }
    this.redraw();
    this.redrawQuick();
    this.redrawSlow();
    this.shogiground.set(makeSgOpts(this.run, !this.run.endAt));
    window.lishogi.pubsub.emit('ply', this.run.moves);
  }

  // When not promotion isn't an option usi in solution might not contain '+'
  private isSameMove(u1: string, u2: string, turn: Color, role?: Role): boolean {
    const usi1 = parseUsi(u1)!;
    const usi2 = parseUsi(u2)!;
    if (isMove(usi1) && isMove(usi2)) {
      return (
        usi1.from === usi2.from &&
        usi1.to === usi2.to &&
        (!!usi1.promotion === !!usi2.promotion ||
          (!!role && pieceForcePromote('standard')({ role: role, color: turn }, usi1.to)))
      );
    }
    return false;
  }

  private redrawQuick = () => setTimeout(this.redraw, 100);
  private redrawSlow = () => setTimeout(this.redraw, 1000);

  private pushToHistory = (win: boolean) =>
    this.run.history.push({
      puzzle: this.run.current.puzzle,
      win,
      // the first puzzle is timed from the clock start, not from page load
      millis: getNow() - Math.max(this.run.current.startAt, this.run.clock.startAt!),
    });

  private incPuzzle = (): boolean => {
    const index = this.run.current.index;
    if (index < this.data.puzzles.length - 1) {
      this.run.current = new CurrentPuzzle(index + 1, this.data.puzzles[index + 1]);
      return true;
    }
    return false;
  };

  isSignedIn = (): boolean => !!this.data.key;

  countWins = (): number => this.run.history.reduce((c, r) => c + (r.win ? 1 : 0), 0);

  runStats = (): StormRecap => ({
    puzzles: this.run.history.length,
    score: this.countWins(),
    moves: this.run.moves,
    errors: this.run.errors,
    combo: this.run.combo.best,
    time: (this.run.endAt! - this.run.clock.startAt!) / 1000,
    highest: this.run.history.reduce(
      (h, r) => (r.win && r.puzzle.rating > h ? r.puzzle.rating : h),
      0,
    ),
    signed: this.vm.signed(),
  });

  toggleFilterSlow = (): void => {
    this.vm.filterSlow = !this.vm.filterSlow;
    this.redraw();
  };

  toggleFilterFailed = (): void => {
    this.vm.filterFailed = !this.vm.filterFailed;
    this.redraw();
  };

  // a run saved in another tab rotates the signing key, so this run can no longer be saved
  private listenOtherTabSaves = () =>
    this.savedMsg.listen(() => {
      if (this.data.key && !this.run.endAt) {
        this.vm.savedInOtherTab = true;
        this.unbindHotkeys();
        this.redraw();
      }
    });

  private checkDupTab = () => {
    const dupTabMsg = window.lishogi.storage.make('storm.tab');
    dupTabMsg.fire(this.data.puzzles[0].id);
    dupTabMsg.listen(ev => {
      if (!this.run.clock.startAt && ev.value == this.data.puzzles[0].id) {
        this.vm.dupTab = true;
        this.unbindHotkeys();
        this.redraw();
      }
    });
  };

  private reload = () => location.reload();

  // play shortcuts only: on other screens they would block focused buttons and links
  private hotkeys = () => {
    if (this.run.endAt || this.vm.lateStart || this.vm.dupTab || this.vm.savedInOtherTab) return;
    window.lishogi.mousetrap.bind('space', this.reload).bind('return', this.endNow);
  };

  private unbindHotkeys = () => window.lishogi.mousetrap.unbind(this.reload).unbind(this.endNow);
}
