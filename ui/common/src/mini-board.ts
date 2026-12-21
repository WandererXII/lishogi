import type { Api as SgApi } from 'shogiground/api';
import type { Config } from 'shogiground/config';
import { usiToSquareNames } from 'shogiops/compat';
import { handRoles } from 'shogiops/position/util';
import { forsythToRole } from 'shogiops/sfen';
import { loadPieceSpriteByVariant } from './assets';
import * as domData from './data';
import { roleToForsyth } from './shogiops';
import { wsSend } from './ws';

const scannedMinis = new Set<HTMLElement>();

export const initAll = (): void => {
  for (const node of scannedMinis) {
    if (!node.isConnected) destroy(node);
  }

  const minis = Array.from(
    document.getElementsByClassName('parse-sfen') as HTMLCollectionOf<HTMLElement>,
  );
  minis.forEach(n => {
    if (innerInit(n)) scannedMinis.add(n);
  });

  const liveMinis = minis.map(m => m.dataset.live).filter(m => m !== undefined);
  if (liveMinis.length) startWatching(liveMinis);
};

export const initOneWithState = (node: HTMLElement, state: MiniBoardState): void => {
  node.dataset.sfen = state.sfen;
  node.dataset.color = state.orientation;
  node.dataset.variant = state.variant;
  if (state.lastMove) node.dataset.lastmove = state.lastMove;
  if (state.playable) node.dataset.playable = '1';
  if (state.noHands) node.dataset.nohands = '1';
  if (state.live) node.dataset.live = state.live;
  initOne(node);
};

const initOne = (node: HTMLElement): void => {
  innerInit(node);
  const live = node.dataset.live;
  if (live) startWatching([live]);
};

const innerInit = (node: HTMLElement): boolean => {
  const state = parseNode(node);
  if (state) {
    let sgWrap = node.firstChild as HTMLElement | null;
    if (!sgWrap) {
      sgWrap = document.createElement('div');
      sgWrap.classList.add('sg-wrap');
      node.appendChild(sgWrap);
    }

    loadPieceSpriteByVariant(state.variant);

    const splitSfen = state.sfen.split(' ');
    const config: Config = {
      orientation: state.orientation,
      coordinates: {
        enabled: false,
      },
      viewOnly: !state.playable,
      sfen: { board: splitSfen[0], hands: splitSfen[2] },
      hands: {
        inlined: state.variant !== 'chushogi' && !state.noHands,
        roles: handRoles(state.variant),
      },
      lastDests: state.lastMove ? usiToSquareNames(state.lastMove) : undefined,
      forsyth: {
        fromForsyth: forsythToRole(state.variant),
        toForsyth: roleToForsyth(state.variant),
      },
      drawable: {
        enabled: false,
        visible: false,
      },
    };
    destroy(node);
    domData.set<SgApi>(node, 'shogiground', window.Shogiground(config, { board: sgWrap }));
    sgWrap.classList.remove('preload');
    node.classList.remove('parse-sfen');
    return true;
  }
  return false;
};

export function destroy(node: HTMLElement): void {
  scannedMinis.delete(node);
  const sg = domData.get<SgApi>(node, 'shogiground');
  if (sg) {
    sg.destroy();
    domData.set(node, 'shogiground', undefined);
  }
}

export function update(node: HTMLElement, sfen: Sfen, lm?: Usi): void {
  const sg = domData.get<SgApi>(node, 'shogiground');
  if (sg) {
    node.dataset.sfen = sfen;
    if (lm) node.dataset.lastmove = lm;
    else delete node.dataset.lastmove;
    const splitSfen = sfen.split(' ');
    sg.set({
      sfen: { board: splitSfen[0], hands: splitSfen[2] },
      lastDests: lm ? usiToSquareNames(lm) : undefined,
    });
  } else {
    console.warn('No sg for update', node);
  }
}

const parseNode = (node: HTMLElement): MiniBoardState | undefined => {
  const sfen = node.dataset.sfen;
  if (!sfen) return undefined;

  return {
    sfen,
    orientation: (node.dataset.color || 'sente') as Color,
    variant: (node.dataset.variant || 'standard') as VariantKey,
    lastMove: node.dataset.lastmove,
    playable: !!node.dataset.playable,
    noHands: !!node.dataset.nohands,
    live: node.dataset.live,
  };
};

const pendingWatch = new Set<string>();

const startWatching = (ids: string[]) => {
  // embeds could use this
  if (window.lishogi.StrongSocket) {
    const scheduled = pendingWatch.size > 0;
    for (const id of ids) pendingWatch.add(id);
    if (scheduled) return;
    // do not start watch again after disconnecting, games are probably dead anyways
    window.lishogi.StrongSocket.initiated.then(() => {
      const all = Array.from(pendingWatch);
      pendingWatch.clear();
      // lila-ws reads at most 16 ids per message
      for (let i = 0; i < all.length; i += 16)
        wsSend('startWatching', all.slice(i, i + 16).join(' '));
    });
  }
};

interface MiniBoardState {
  variant: VariantKey;
  sfen: string;
  orientation: Color;
  lastMove?: string;
  playable?: boolean;
  noHands?: boolean;
  live?: string;
}
