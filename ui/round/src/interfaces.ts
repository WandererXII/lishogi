import type { ChatPlugin } from 'chat/interfaces';
import type { PrefTypes } from 'common/prefs';
import type { GameData, Status } from 'game/interfaces';
import type { MoveMetadata as SgMoveMetadata } from 'shogiground/types';
import type { VNode } from 'snabbdom';
import type { Centis, ClockData, Seconds } from './clock/clock-ctrl';
import type { CorresClockData } from './corres-clock/corres-clock-ctrl';
import type RoundController from './ctrl';

export interface Untyped {
  [key: string]: any;
}

export interface NvuiPlugin {
  render(ctrl: RoundController): VNode;
}

export interface SocketOpts {
  ackable: boolean;
  withLag?: boolean;
  millis?: number;
}

export interface SocketUsi {
  u: Usi;
  b?: 1;
}

export interface RoundData extends GameData {
  clock?: ClockData;
  pref: Pref;
  usis: Usi[];
  moveClocks?: [Centis, number][]; // with the spent periods
  forecast?: ForecastStep[][];
  correspondence?: CorresClockData;
  tv?: Tv;
  userTv?: {
    id: string;
  };
  expiration?: Expiration;
}

export interface ForecastStep {
  ply: Ply;
  usi: Usi;
  sfen: Sfen;
  check?: boolean;
}

interface Expiration {
  idleMillis: number;
  movedAt: number; // not in the JSON: set by round.massage and apiUsi
  millisToMove: number;
}

interface Tv {
  channel: string;
}

export interface RoundOpts {
  data: RoundData;
  socketVersion: number;
  userId?: string;
  socketSend: Socket.Send;
  onChange(d: RoundData): void;
  klasses: string[];
  chat?: Chat;
}

interface Chat {
  preset: 'start' | 'end' | undefined;
  parseMoves?: boolean;
  plugin?: ChatPlugin;
  alwaysEnabled: boolean;
  noteId?: string;
  noteAge?: number;
  noteText?: string;
}

export interface ApiUsi {
  ply: Ply;
  sfen: Sfen;
  usi: Usi;
  check?: boolean;
  clock?: {
    sente: Seconds;
    gote: Seconds;
    sPer: number;
    gPer: number;
    lag?: Centis;
  };
  status?: Status;
  winner?: Color;
}

export interface ApiEnd {
  winner?: Color;
  status: Status;
  ratingDiff?: {
    sente: number;
    gote: number;
  };
  provisionals?: {
    sente: boolean;
    gote: boolean;
  };
  boosted: boolean;
  clock?: {
    sc: Centis;
    gc: Centis;
    sp: number;
    gp: number;
  };
  illegalUsi?: Usi;
}

export interface AnalysisProgress {
  analysis: { partial?: boolean };
  tree: Tree.Node;
}

interface Pref {
  animationDuration: number;
  clockSound: boolean;
  clockAudible: PrefTypes['clockAudible'];
  clockTenths: PrefTypes['clockTenths'];
  confirmResign: boolean;
  coords: PrefTypes['coords'];
  destination: boolean;
  dropDestination: boolean;
  enablePremove: boolean;
  highlightLastDests: boolean;
  highlightCheck: boolean;
  squareOverlay: boolean;
  keyboardMove: boolean;
  moveEvent: PrefTypes['moveEvent'];
  replay: PrefTypes['replay'];
  submitMove: boolean;
  resizeHandle: PrefTypes['resizeHandle'];
}

export type MoveMetadata = Partial<SgMoveMetadata>;

export type Position = 'top' | 'bottom';
