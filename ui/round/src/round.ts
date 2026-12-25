import { makeNotationWithPosition } from 'shogi/notation';
import { scalashogiCharPair } from 'shogiops/compat';
import { initialSfen, makeSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop } from 'shogiops/types';
import { parseUsi } from 'shogiops/util';
import type { RoundData } from './interfaces';

export function buildTree(d: RoundData): Tree.Node {
  const variant = d.game.variant.key;
  const startPly = d.game.startedAtPly ?? 0;

  // an unreadable initial sfen falls back to the variant's default
  let pos = parseSfen(variant, d.game.initialSfen || initialSfen(variant), false).unwrap(
    p => p,
    () => parseSfen(variant, initialSfen(variant), false).unwrap(),
  );
  let last: MoveOrDrop | undefined;

  const root: Tree.Node = {
    id: '',
    ply: startPly,
    sfen: makeSfen(pos),
    check: pos.isCheck(),
    children: [],
  };
  let node = root;
  for (const usi of d.usis) {
    const md = parseUsi(usi);
    // keep the moves up to the first invalid one
    if (!md || !pos.isLegal(md)) {
      console.error(`Invalid move ${node.ply - startPly + 1} in game ${d.game.id}: ${usi}`);
      break;
    }
    const notation = makeNotationWithPosition(pos, md, last);
    pos = pos.play(md);
    last = md;
    const next: Tree.Node = {
      id: scalashogiCharPair(md, variant),
      ply: node.ply + 1,
      usi,
      sfen: makeSfen(pos),
      notation,
      check: pos.isCheck(),
      children: [],
    };
    node.children.push(next);
    node = next;
  }
  return root;
}

export function massage(d: RoundData): void {
  if (d.clock) {
    d.clock.pref = d.clock.pref || {};
    d.clock.pref.showTenths = d.pref.clockTenths;
    d.clock.pref.clockAudible = d.pref.clockAudible;
    d.clock.pref.lowClockSound = !d.simul && !!d.pref.clockSound;
  }

  if (d.expiration) d.expiration.movedAt = Date.now() - d.expiration.idleMillis;

  if (d.opponent.isGone) d.opponent.gone = true;
}
