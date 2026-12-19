import type { Config } from './interfaces';
import { getNow } from './util';

export class Clock {
  startAt: number | undefined;
  initialMillis: number;

  public constructor(config: Config) {
    this.initialMillis = config.clock.initial * 1000;
  }

  start = (): void => {
    if (!this.startAt) this.startAt = getNow();
  };

  millis = (): number =>
    this.startAt ? Math.max(0, this.startAt + this.initialMillis - getNow()) : this.initialMillis;

  addSeconds = (seconds: number): void => {
    this.initialMillis += seconds * 1000;
  };

  flag = (): boolean => !this.millis();
}
