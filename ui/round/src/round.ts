import { makeNotationWithPosition } from 'shogi/notation';
import { scalashogiCharPair } from 'shogiops/compat';
import type { Position } from 'shogiops/position/position';
import { initialSfen, makeSfen, parseSfen } from 'shogiops/sfen';
import { parseUsi } from 'shogiops/util';
import type { RoundData } from './interfaces';

function makeNode(before: Position, after: Position, usi: Usi, parent: Tree.Node): Tree.Node {
  const md = parseUsi(usi)!;
  return {
    id: scalashogiCharPair(md, before.rules),
    ply: parent.ply + 1,
    usi,
    sfen: makeSfen(after),
    notation: makeNotationWithPosition(before, md, parent.usi ? parseUsi(parent.usi) : undefined),
    check: after.isCheck(),
    children: [],
  };
}

// undefined if the move is illegal
export function nextNode(d: RoundData, parent: Tree.Node, usi: Usi): Tree.Node | undefined {
  const md = parseUsi(usi);
  const pos = parseSfen(d.game.variant.key, parent.sfen, false);
  if (!md || !pos.isOk || !pos.value.isLegal(md)) return;
  return makeNode(pos.value, pos.value.play(md), usi, parent);
}

export function buildTree(d: RoundData): Tree.Node {
  const variant = d.game.variant.key;
  const startPly = d.game.startedAtPly ?? 0;

  // an unreadable initial sfen falls back to the variant's default
  let pos = parseSfen(variant, d.game.initialSfen || initialSfen(variant), false).unwrap(
    p => p,
    () => parseSfen(variant, initialSfen(variant), false).unwrap(),
  );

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
    const after = pos.play(md);
    const next = makeNode(pos, after, usi, node);
    pos = after;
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
