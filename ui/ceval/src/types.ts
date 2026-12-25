import type { Prop } from 'common/common';
import type { createDropdownMenu } from 'common/dropdown-menu';
import type { StoredBooleanProp, StoredProp } from 'common/storage';
import type { Outcome } from 'shogiops/types';

export type CevalTechnology = 'hce' | 'nnue' | 'none'; // at least show cloud analysis for none

/** NNUE engine variants shipped with the client. */
export type NnueEngine = 'yaneuraou-mini' | 'yaneuraou-micro' | 'nagisa' | 'p2shogi';

export type EngineModel = NnueEngine | 'fairy';

export interface Eval {
  cp?: number;
  mate?: number;
}

export interface Config {
  threads: number;
  hashSize: number;
}

export interface Work {
  variant: VariantKey;
  threads: number;
  hashSize: number;
  enteringKingRule: boolean;
  stopRequested: boolean;

  path: string;
  maxDepth: number;
  multiPv: number;
  ply: number;
  threatMode: boolean;
  initialSfen: string;
  currentSfen: string;
  moves: string[];
  emit: (ev: Tree.LocalEval) => void;
}

export interface EvalMeta {
  path: string;
  threatMode: boolean;
}

export interface CevalOpts {
  storageKeyPrefix?: string;
  multiPvDefault?: number;
  possible: boolean;
  variant: Variant;
  initialSfen: string | undefined;
  emit: (ev: Tree.LocalEval, meta: EvalMeta) => void;
  setAutoShapes: () => void;
  clearEvals: () => void;
  startCeval: () => void;
  confirmReload?: () => boolean;
  redraw: () => void;

  ongoing: boolean;
  getNode: () => Tree.Node;
  getOrientation: () => Color;
  currentEvals: () => NodeEvals;
  nextNodeBest: () => Usi | undefined;
  outcome: () => Outcome | undefined;
  isImpasse: () => boolean;
  showComputer: () => boolean;
  showEvalGauge: () => boolean;
  threatMode: () => boolean;
  disableThreatMode?: () => boolean;
  toggleThreatMode: () => void;
  toggleCeval: () => void;
  playUsiList: (usiList: Usi[]) => void;
}

export interface Hovering {
  sfen: string;
  usi: string;
}

export interface PvBoard {
  sfen: string;
  usi: string;
}

export interface Started {
  path: string;
  steps: Step[];
  threatMode: boolean;
}

export interface CevalCtrl {
  readonly opts: CevalOpts;
  goDeeper(): void;
  canGoDeeper(): boolean;
  effectiveMaxDepth(): number;
  technology: CevalTechnology;
  downloadProgress: Prop<number>;
  failed: Prop<boolean>;
  allowed: Prop<boolean>;
  enabled: Prop<boolean>;
  possible: boolean;
  analysable(sfen: string): boolean;
  cachable: boolean;
  isComputing(): boolean;
  variant: Variant;
  setHovering: (sfen: string, usi?: string) => void;
  setPvBoard: (pvBoard: PvBoard | null) => void;
  settingsMenu: ReturnType<typeof createDropdownMenu>;
  showAutoShapes: StoredBooleanProp;
  showGauge: StoredBooleanProp;
  showMoveAnnotation: StoredBooleanProp;
  setAutoShapes(): void;
  restart(clearEvals?: boolean): void;
  multiPv: StoredProp<number>;
  enteringKingRule: StoredBooleanProp;
  start: (path: string, steps: Step[], threatMode?: boolean) => void;
  stop(): void;
  threads(): number;
  setThreads(threads: number): void;
  readonly maxThreads: number;
  hashSize(): number;
  setHashSize(hash: number): void;
  maxHashSize: number;
  infinite: StoredBooleanProp;
  supportsNnue: boolean;
  readonly model: EngineModel;
  selectModel(value: EngineModel): boolean; // whether it was changed
  hovering: Prop<Hovering | null>;
  pvBoard: Prop<PvBoard | null>;
  toggle(): void;
  destroy(): void;
  redraw(): void;
}

export interface NodeEvals {
  client?: Tree.ClientEval;
  server?: Tree.ServerEval;
}

export interface Step {
  ply: number;
  sfen: string;
  usi?: string;
  threat?: Tree.ClientEval;
  ceval?: Tree.ClientEval;
}
