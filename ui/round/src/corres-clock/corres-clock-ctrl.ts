import type { Millis, Seconds } from '../clock/clock-ctrl';
import type RoundController from '../ctrl';

export interface CorresClockData {
  daysPerTurn: number;
  increment: Seconds;
  sente: Seconds;
  gote: Seconds;
}

export interface CorresClockController {
  root: RoundController;
  fullTime: Seconds;
  update(sente: Seconds, gote: Seconds): void;
  tick(color: Color): void;
  millisOf(color: Color): Millis;
}

interface Times {
  sente: Millis;
  gote: Millis;
  lastUpdate: Millis;
}

export function ctrl(
  root: RoundController,
  data: CorresClockData,
  onFlag: () => void,
): CorresClockController {
  let times: Times;

  // the gift eligibility is read from the game data
  function syncData(): void {
    const d = root.data.correspondence;
    if (!d) return;
    d.sente = times.sente / 1000;
    d.gote = times.gote / 1000;
  }

  function update(sente: Seconds, gote: Seconds): void {
    times = {
      sente: sente * 1000,
      gote: gote * 1000,
      lastUpdate: performance.now(),
    };
    syncData();
  }
  update(data.sente, data.gote);

  function tick(color: Color): void {
    const now = performance.now();
    times[color] -= now - times.lastUpdate;
    times.lastUpdate = now;
    syncData();
    if (times[color] <= 0) onFlag();
  }

  function millisOf(color: Color): Millis {
    return Math.max(0, times[color]);
  }

  return {
    root,
    fullTime: data.increment,
    millisOf,
    update,
    tick,
  };
}
