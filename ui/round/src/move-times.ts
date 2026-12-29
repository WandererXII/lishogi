import { compactDuration, renderTime } from 'common/clock';
import { playable } from 'game';
import { opposite } from 'shogiops/util';
import type { Centis, Millis, Seconds } from './clock/clock-ctrl';
import type RoundController from './ctrl';
import type { ApiUsi } from './interfaces';

interface MoveClock {
  centis: Centis;
  periods: number;
}

// the server sends the move times on load, the ones of later moves are worked out here
export default class MoveTimes {
  // after each move
  clocks: MoveClock[] = [];
  private turnStart!: Millis;
  private remaining: Seconds = 0; // on the clock at the start of the turn
  private sentAt?: Millis;

  constructor(readonly ctrl: RoundController) {
    this.load();
  }

  load = (): void => {
    const { clock, game, moveClocks } = this.ctrl.data;
    if (moveClocks) this.clocks = moveClocks.map(([centis, periods]) => ({ centis, periods }));
    const elapsed = game.turnMillis ?? 0;
    this.startTurn(clock && clock[game.player] + elapsed / 1000, -elapsed);
  };

  startTurn = (remaining: Seconds = 0, delay: Millis = 0): void => {
    this.turnStart = Date.now() + delay;
    this.remaining = remaining;
    this.sentAt = undefined;
  };

  addTime = (color: Color, time: Centis): void => {
    if (color === this.ctrl.data.game.player) this.remaining += time / 100;
  };

  onSend = (): void => {
    this.sentAt = Date.now();
  };

  onMove = (o: ApiUsi): void => {
    const d = this.ctrl.data;
    const color: Color = o.ply % 2 ? 'sente' : 'gote';
    const next = opposite(color);
    const index = this.index(o.ply);

    if (!d.clock) {
      d.game.corresMoveTimes ??= [];
      d.game.corresMoveTimes[index] = Math.round(this.elapsed(Date.now()));
    } else if (d.game.moveCentis && o.clock) {
      // the clock starts after the first two moves
      const seconds = index < 2 ? 0 : this.clockSeconds(color, o.clock);
      d.game.moveCentis[index] = Math.round(Math.max(0, seconds) * 100);
    }

    if (d.clock && o.clock)
      this.clocks[index] = {
        centis: Math.round(o.clock[color] * 100),
        periods: color === 'sente' ? o.clock.sPer : o.clock.gPer,
      };

    const ownTurn = !d.player.spectator && next === d.player.color;
    this.startTurn(o.clock?.[next], ownTurn ? 0 : (o.clock?.lag ?? 0) * 10);
  };

  render = (ply: Ply): string | undefined => {
    const { moveCentis, corresMoveTimes } = this.ctrl.data.game;
    const index = this.index(ply);
    const centis = moveCentis?.[index];
    if (centis !== undefined) return renderTime(centis, false);
    const seconds = corresMoveTimes?.[index] ?? undefined;
    return seconds === undefined ? undefined : compactDuration(seconds);
  };

  // of the player after the given number of moves, undefined if they haven't moved yet
  clockAfter = (color: Color, nbMoves: number): MoveClock | undefined => {
    const startsWith: Color = (this.ctrl.data.game.startedAtPly ?? 0) % 2 ? 'gote' : 'sente';
    const parity = color === startsWith ? 0 : 1;
    const last = nbMoves - 1;
    return this.clocks[last % 2 === parity ? last : last - 1];
  };

  private index = (ply: Ply): number => ply - 1 - (this.ctrl.data.game.startedAtPly ?? 0);

  private elapsed = (until: Millis): Seconds => Math.max(0, until - this.turnStart) / 1000;

  private clockSeconds = (color: Color, clock: NonNullable<ApiUsi['clock']>): Seconds => {
    // byoyomi is refilled after each move, so the clock doesn't tell the time spent
    if (color === 'sente' ? clock.sPer : clock.gPer) return this.elapsed(this.sentAt ?? Date.now());
    const d = this.ctrl.data;
    const increment = playable(d) && !this.ctrl.goneBerserk[color] ? d.clock!.increment : 0;
    return this.remaining - clock[color] + increment;
  };
}
