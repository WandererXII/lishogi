import { makeNotationWithPosition } from 'shogi/notation';
import { initialSfen, makeSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop } from 'shogiops/types';
import { parseUsi } from 'shogiops/util';
import type { RoundData, Step } from './interfaces';

export function firstPly(d: RoundData): number {
  return d.steps[0].ply;
}

export function lastPly(d: RoundData): number {
  return lastStep(d).ply;
}

export function lastStep(d: RoundData): Step {
  return d.steps[d.steps.length - 1];
}

export function plyStep(d: RoundData, ply: number): Step {
  return d.steps[ply - firstPly(d)];
}

function buildSteps(d: RoundData): Step[] {
  const variant = d.game.variant.key;
  const startPly = d.game.startedAtPly ?? 0;

  // an unreadable initial sfen falls back to the variant's default
  let pos = parseSfen(variant, d.game.initialSfen || initialSfen(variant), false).unwrap(
    p => p,
    () => parseSfen(variant, initialSfen(variant), false).unwrap(),
  );
  let last: MoveOrDrop | undefined;

  const steps: Step[] = [{ ply: startPly, sfen: makeSfen(pos), check: pos.isCheck() }];
  for (const usi of d.usis) {
    const md = parseUsi(usi);
    // keep the moves up to the first invalid one
    if (!md || !pos.isLegal(md)) {
      console.error(`Invalid move ${steps.length} in game ${d.game.id}: ${usi}`);
      break;
    }
    const notation = makeNotationWithPosition(pos, md, last);
    pos = pos.play(md);
    last = md;
    steps.push({
      ply: startPly + steps.length,
      usi,
      sfen: makeSfen(pos),
      notation,
      check: pos.isCheck(),
    });
  }
  return steps;
}

export function massage(d: RoundData): void {
  d.steps = buildSteps(d);

  if (d.clock) {
    d.clock.pref = d.clock.pref || {};
    d.clock.pref.showTenths = d.pref.clockTenths;
    d.clock.pref.clockAudible = d.pref.clockAudible;
    d.clock.pref.lowClockSound = !d.simul && !!d.pref.clockSound;
  }

  if (d.expiration) d.expiration.movedAt = Date.now() - d.expiration.idleMillis;

  if (d.opponent.isGone) d.opponent.gone = true;
}
