import notify from 'common/notification';
import { once } from 'common/storage';
import { i18n } from 'i18n';
import type { TournamentDataFull } from './interfaces';

let countDownTimeout: number | undefined;
let countDownTarget = 0;
const li = window.lishogi;

function doCountDown(targetTime: number) {
  let started = false;

  return function curCounter() {
    const secondsToStart = (targetTime - performance.now()) / 1000;

    const bestTick = Math.max(0, Math.round(secondsToStart));
    if (bestTick <= 10 && bestTick > 0) {
      li.sound.countdown(bestTick);
    }

    if (bestTick > 1) {
      const nextTick = Math.min(10, bestTick - 1);
      countDownTimeout = setTimeout(
        curCounter,
        1000 * Math.min(1.1, Math.max(0.8, secondsToStart - nextTick)),
      );
    }

    if (!started && bestTick <= 10) {
      started = true;
      notify(i18n('tournamentIsStarting'));
    }
  };
}

export function end(data: TournamentDataFull): void {
  if (!data.me) return;
  if (!data.isRecentlyFinished) return;
  if (!once(`tournament.end.sound.${data.id}`)) return;

  let soundKey = 'other';
  if (data.me.rank < 4) soundKey = '1';
  else if (data.me.rank < 11) soundKey = '2';
  else if (data.me.rank < 21) soundKey = '3';

  const soundName = `tournament-${soundKey}`;
  li.sound.play(soundName);
}

const debug = false;
export function countDown(data: TournamentDataFull): void {
  const secondsToStart = debug ? 11 : data.secondsToStart;

  if (!data.me || !secondsToStart || data.system !== 'arena') {
    if (countDownTimeout) clearTimeout(countDownTimeout);
    countDownTimeout = undefined;
    if (!debug) return;
  }
  const target = performance.now() + 1000 * (secondsToStart || 0) - 100;
  // restart only if the start was moved
  if (countDownTimeout && Math.abs(target - countDownTarget) < 2000) return;
  clearTimeout(countDownTimeout);
  countDownTimeout = undefined;
  if (!secondsToStart || secondsToStart > 60 * 60 * 24) return;

  countDownTarget = target;
  countDownTimeout = setTimeout(doCountDown(target), 900); // wait 900ms before starting countdown.

  // preloads countdown sounds and we will use game sounds anyway
  li.sound.loadGameSounds(true);
}
