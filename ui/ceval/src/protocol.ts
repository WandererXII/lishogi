import { defined } from 'common/common';
import { makeSfen, parseSfen } from 'shogiops/sfen';
import { opposite, parseUsi } from 'shogiops/util';
import {
  fromFairyDobutsuFormat,
  fromFairyKyotoFormat,
  toFairyDobutsuFormat,
  toFairyKyotoFormat,
} from './fairy';
import type { Config, Work } from './types';

const minDepth = 6;
const maxSearchPlies = 245;

export class Protocol {
  public engineName: string | undefined;
  public config: Config | undefined;

  private work: Work | undefined;
  private currentEval: Tree.LocalEval | undefined;
  private expectedPvs = 1;

  private nextWork: Work | undefined;
  private reloading = false;

  private send: ((cmd: string) => void) | undefined;
  private options: Map<string, string | number> = new Map<string, string>();

  connected(send: (cmd: string) => void): void {
    this.send = send;

    // Threads is always sent on usiok, engine defaults differ
    this.options = new Map([['MultiPV', '1']]);
    // hold work until the startup readyok, like an option handshake
    this.reloading = true;
    this.send('usi');
  }

  private setOption(name: string, value: string | number): boolean {
    value = value.toString();
    if (this.send && this.options.get(name) !== value) {
      this.send(`setoption name ${name} value ${value}`);
      this.options.set(name, value);
      return true;
    } else return false;
  }

  private isReady(): void {
    if (this.send) this.send('isready');
  }

  received(command: string): void {
    const parts = command.trim().split(/\s+/g);
    if (parts[0] === 'usiok') {
      if (this.isYaneuraOu()) this.setOption('EnteringKingRule', 'CSARule27H');
      else this.setOption('USI_AnalyseMode', 'true');
      this.setOption('USI_Hash', this.config?.hashSize || 16);
      this.setOption('Threads', this.config?.threads || 1);
      this.send?.('usinewgame');
      this.isReady();
    } else if (parts[0] === 'readyok') {
      this.swapWork(this.reloading);
    } else if (parts[0] === 'id' && parts[1] === 'name') {
      this.engineName = parts.slice(2).join(' ');
    } else if (parts[0] === 'bestmove') {
      if (this.work && this.currentEval) this.work.emit(this.currentEval);
      this.work = undefined;
      this.swapWork();
      return;
    } else if (this.work && !this.work.stopRequested && parts[0] === 'info') {
      let depth = 0;
      let nodes: number | undefined;
      let multiPv = 1;
      let elapsedMs: number | undefined;
      let evalType: string | undefined;
      let isMate = false;
      let povEv: number | undefined;
      let moves: string[] = [];
      for (let i = 1; i < parts.length; i++) {
        switch (parts[i]) {
          case 'depth':
            depth = Number.parseInt(parts[++i]);
            break;
          case 'nodes':
            nodes = Number.parseInt(parts[++i]);
            break;
          case 'multipv':
            multiPv = Number.parseInt(parts[++i]);
            break;
          case 'time':
            elapsedMs = Number.parseInt(parts[++i]);
            break;
          case 'score':
            isMate = parts[++i] === 'mate';
            povEv = Number.parseInt(parts[++i]);
            if (parts[i + 1] === 'lowerbound' || parts[i + 1] === 'upperbound')
              evalType = parts[++i];
            break;
          case 'pv':
            moves =
              this.work.variant === 'kyotoshogi'
                ? fromFairyKyotoFormat(parts.slice(++i))
                : this.work.variant === 'dobutsu'
                  ? fromFairyDobutsuFormat(parts.slice(++i))
                  : parts.slice(++i);
            // shouldn't happen
            if (['resign', 'win'].includes(moves[0])) {
              console.warn('Received', moves[0], 'for', this.work);
              moves = [];
            }
            i = parts.length;
            break;
        }
      }

      // Sometimes we get #0. Let's just skip it.
      if (isMate && !povEv) return;

      // Track max pv index to determine when pv prints are done.
      if (this.expectedPvs < multiPv) this.expectedPvs = multiPv;

      if (
        (depth < minDepth && !isMate) ||
        !defined(nodes) ||
        !defined(elapsedMs) ||
        !defined(povEv)
      )
        return;

      const pivot = this.work.threatMode ? 0 : 1;
      const ev = this.work.ply % 2 === pivot ? -povEv : povEv;

      // For now, ignore most upperbound/lowerbound messages.
      // However non-primary pvs may only have an upperbound.
      if (evalType && multiPv === 1) return;

      const pvData = {
        moves,
        cp: isMate ? undefined : ev,
        mate: isMate ? ev : undefined,
      };

      if (multiPv === 1) {
        this.currentEval = {
          sfen: this.work.currentSfen,
          maxDepth: this.work.maxDepth,
          depth,
          enteringKingRule: this.work.enteringKingRule,
          knps: nodes / elapsedMs,
          nodes,
          cp: isMate ? undefined : ev,
          mate: isMate ? ev : undefined,
          pvs: [pvData],
          millis: elapsedMs,
        };
      } else if (this.currentEval) {
        this.currentEval.pvs.push(pvData);
        this.currentEval.depth = Math.min(this.currentEval.depth, depth);
      }

      if (multiPv === this.expectedPvs && this.currentEval) {
        this.work.emit(this.currentEval);

        // Depth limits are nice in the user interface, but in clearly decided
        // positions the usual depth limits are reached very quickly due to
        // pruning. Therefore not using `go depth ${this.work.maxDepth}` and
        // manually ensuring engine gets to spend a minimum amount of
        // time/nodes on each position.
        if (
          depth >= this.work.maxDepth &&
          elapsedMs > 8000 &&
          nodes > 4000 * Math.exp(this.work.maxDepth * 0.3)
        )
          this.stop();
      }
    }
  }

  private stop(): void {
    if (this.work && !this.work.stopRequested) {
      this.work.stopRequested = true;
      this.send?.('stop');
    }
  }

  private swapWork(reloaded = false): void {
    this.reloading = false;

    if (!this.send || (this.work && !reloaded)) return;

    if (!reloaded || !this.work) {
      this.work = this.nextWork;
      this.nextWork = undefined;
    }

    if (this.work) {
      this.currentEval = undefined;
      this.expectedPvs = 1;

      if (this.work.variant !== 'standard' || this.options.has('USI_Variant'))
        this.setOption(
          'USI_Variant',
          this.work.variant === 'standard' ? 'shogi' : this.work.variant,
        );

      const enteringKingRule = this.isYaneuraOu()
        ? this.work.enteringKingRule
          ? 'CSARule27H'
          : 'NoEnteringKing'
        : undefined;

      const threadChange = this.setOption('Threads', this.work.threads || 1);
      const hashChange = this.setOption('USI_Hash', this.work.hashSize || 16);
      const enteringKingRuleChange = enteringKingRule
        ? this.setOption('EnteringKingRule', enteringKingRule)
        : false;
      const multiPvChange = this.setOption('MultiPV', this.work.multiPv);

      if (threadChange || hashChange || enteringKingRuleChange || multiPvChange) {
        this.reloading = true;
        this.isReady();
        return;
      }

      const sanitized = this.sanitizeForEngine(this.work);
      const command =
        this.work.variant === 'kyotoshogi'
          ? toFairyKyotoFormat(sanitized.initialSfen, sanitized.moves)
          : this.work.variant === 'dobutsu'
            ? toFairyDobutsuFormat(sanitized.initialSfen, sanitized.moves)
            : ['position sfen', sanitized.initialSfen, 'moves', ...sanitized.moves].join(' ');
      this.send(command);

      this.send(
        this.work.maxDepth >= 99
          ? `go depth ${maxSearchPlies}` // 'go infinite' would not finish even if entire tree search completed
          : 'go movetime 90000',
      );
    }
  }

  isYaneuraOu(): boolean {
    return /^(YaneuraOu|NAGISA_V4\b|p2shogi\b)/.test(this.engineName ?? '');
  }

  compute(nextWork: Work | undefined): void {
    this.nextWork = nextWork;
    // go not sent yet, so no bestmove will come; the pending readyok picks up nextWork
    if (this.reloading) {
      this.work = undefined;
      return;
    }
    this.stop();
    this.swapWork();
  }

  isComputing(): boolean {
    return !!this.work && !this.work.stopRequested;
  }

  private sanitizeForEngine(work: Work): {
    initialSfen: Sfen;
    moves: Usi[];
  } {
    // fairy fails if opposite check occurs anywhere in the game
    if (work.variant === 'dobutsu') {
      const variant = work.variant;
      const pos = parseSfen(variant, work.initialSfen, false);
      if (!pos.isOk) return { initialSfen: work.initialSfen, moves: work.moves };

      const wMoves = work.moves.filter(wm => !!wm);
      let oppositeCheckOccurred = false;
      let position = pos.value;

      for (const wMove of wMoves) {
        const parsedWMove = parseUsi(wMove);
        if (!parsedWMove) {
          console.error('Failed to parse usi: ', wMove);
          return { initialSfen: work.initialSfen, moves: work.moves };
        }

        position = position.play(parsedWMove);
        if (position.isCheck(opposite(position.turn))) oppositeCheckOccurred = true;
      }

      if (oppositeCheckOccurred) return { initialSfen: makeSfen(position), moves: [] };

      return { initialSfen: work.initialSfen, moves: work.moves };
    } else return { initialSfen: work.initialSfen, moves: work.moves };
  }
}
