import { defined, type Prop, prop } from 'common/common';
import throttle from 'common/throttle';
import { parseSfen } from 'shogiops/sfen';

export interface EvalCache {
  onCeval(): void;
  fetch(path: Tree.Path, multiPv: number): void;
  onCloudEval(serverEval: Tree.CloudEvalHit): void;
  upgradable: Prop<boolean>;
}

const evalPutMinDepth = 20;
const evalPutMinNodes = 3e6;
const evalPutMaxMoves = 12;

function qualityCheck(ev: Tree.ClientEval): boolean {
  // below 500k nodes, the eval might come from an imminent fourfold repetition
  // and should therefore be ignored
  // todo - review the numbers for yaneuraou
  return ev.nodes > 500000 && (ev.depth >= evalPutMinDepth || ev.nodes > evalPutMinNodes);
}

// from client eval to server eval
function toPutData(variant: VariantKey, ev: Tree.ClientEval) {
  const data: any = {
    sfen: ev.sfen,
    knodes: Math.round(ev.nodes / 1000),
    depth: ev.depth,
    pvs: ev.pvs.map(pv => {
      return {
        cp: pv.cp,
        mate: pv.mate,
        moves: pv.moves.slice(0, evalPutMaxMoves).join(' '),
      };
    }),
  };
  if (variant !== 'standard') data.variant = variant;
  return data;
}

// from server eval to client eval
function toCeval(e: Tree.CloudEvalHit): Tree.CloudEval {
  const res: Tree.CloudEval = {
    sfen: e.sfen,
    nodes: e.knodes * 1000,
    depth: e.depth,
    pvs: e.pvs.map(from => {
      const to: Tree.PvData = {
        moves: from.moves.split(' '),
      };
      if (defined(from.cp)) to.cp = from.cp;
      else to.mate = from.mate;
      return to;
    }),
    cloud: true,
    maxDepth: undefined,
    millis: undefined,
  };
  if (defined(res.pvs[0].cp)) res.cp = res.pvs[0].cp;
  else res.mate = res.pvs[0].mate;
  return res;
}

interface Opts {
  variant: VariantKey;
  canGet: () => boolean;
  canPut: () => boolean;
  getNode: () => Tree.Node;
  send: Socket.Send;
  receive: (ev: Tree.ClientEval, path: Tree.Path, isThreat: boolean) => void;
  multiPv: () => number;
  enteringKingRule: () => boolean;
}

function legalMoveCount(variant: VariantKey, sfen: Sfen): number {
  return parseSfen(variant, sfen, false).unwrap(
    pos => {
      let n = 0;
      for (const dests of pos.allMoveDests().values()) n += dests.size();
      for (const dests of pos.allDropDests().values()) n += dests.size();
      return n;
    },
    _ => 0,
  );
}

export function make(opts: Opts): EvalCache {
  const fetchedBySfen: Record<string, Tree.CloudEvalHit | undefined> = {};
  const requestedMultiPv: Record<string, number> = {};
  const upgradable = prop(false);
  // cloud evals are computed with the entering-king rule, and the server sends fewer lines
  // than asked only when the position has fewer legal moves
  const deliver = (serverEval: Tree.CloudEvalHit, path: Tree.Path) => {
    if (!opts.enteringKingRule()) return;
    const multiPv = opts.multiPv();
    if (
      serverEval.pvs.length < multiPv &&
      serverEval.pvs.length < legalMoveCount(opts.variant, serverEval.sfen)
    )
      return;
    opts.receive(toCeval(serverEval), path, false);
  };
  return {
    onCeval: throttle(1000, () => {
      const node = opts.getNode();
      const ev = node.ceval;
      const fetched = fetchedBySfen[node.sfen];
      if (
        ev &&
        !ev.cloud &&
        ev.enteringKingRule &&
        node.sfen in fetchedBySfen &&
        (!fetched || fetched.depth < ev.depth) &&
        qualityCheck(ev) &&
        opts.canPut()
      ) {
        opts.send('evalPut', toPutData(opts.variant, ev));
      }
    }),
    fetch(path: Tree.Path, multiPv: number): void {
      const node = opts.getNode();
      if (node.ceval?.cloud || !opts.canGet() || !opts.enteringKingRule()) return;
      if (node.sfen in fetchedBySfen && requestedMultiPv[node.sfen] >= multiPv) {
        const serverEval = fetchedBySfen[node.sfen];
        if (serverEval) deliver(serverEval, path);
        return;
      }
      // keep an earlier eval, if any, for evalPut
      if (!(node.sfen in fetchedBySfen)) fetchedBySfen[node.sfen] = undefined;
      requestedMultiPv[node.sfen] = multiPv;
      const obj: any = {
        sfen: node.sfen,
        path,
      };
      if (opts.variant !== 'standard') obj.variant = opts.variant;
      if (multiPv > 1) obj.mpv = multiPv;
      if (upgradable()) obj.up = true;
      opts.send('evalGet', obj);
    },
    onCloudEval(serverEval) {
      fetchedBySfen[serverEval.sfen] = serverEval;
      deliver(serverEval, serverEval.path);
    },
    upgradable,
  };
}
