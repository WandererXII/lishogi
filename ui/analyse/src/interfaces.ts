import type { AnalyseGame, Clock, Player } from 'game/interfaces';
import type { VNode } from 'snabbdom';
import type AnalyseController from './ctrl';
import type { ForecastData } from './forecast/interfaces';
import type { StudyChapterServerEval } from './study/interfaces';

export interface NvuiPlugin {
  render(ctrl: AnalyseController): VNode;
}

// similar, but not identical, to game/GameData
export interface AnalyseData {
  game: AnalyseGame;
  player: Player;
  opponent: Player;
  orientation: Color;
  spectator?: boolean; // for compat with GameData, for game functions
  takebackable?: boolean;
  moretimeable?: boolean;
  analysis?: Analysis;
  userAnalysis?: boolean;
  forecast?: ForecastData;
  treeParts: Tree.Node[];
  evalPut?: boolean;
  clock?: Clock;
  tags?: string[][];
  pref: any;
  userTv?: {
    id: string;
  };
}

export interface ServerEvalData {
  ch?: string; // only in studies
  analysis?: Analysis;
  tree: Tree.Node;
  serverEval?: StudyChapterServerEval;
}

interface Analysis {
  id: string;
  sente: AnalysisSide;
  gote: AnalysisSide;
  partial?: boolean;
}

interface AnalysisSide {
  acpl?: number;
  inaccuracy: number;
  mistake: number;
  blunder: number;
}

export interface AnalyseOpts {
  data: AnalyseData;
  userId: string | null;
  mode: 'replay' | 'study' | 'analyse';
  socketSend: Socket.Send;
  study?: any;
  tagTypes?: string;
  side?: HTMLElement;
  meta?: HTMLElement; // separated to prevent chat layout shift
  streamers?: HTMLElement;
  buttons?: HTMLElement;
  underboard?: HTMLElement;
  blindContent?: HTMLElement;
  chat: any;
  socketVersion: number;
  playerId?: string;
}

export type Conceal = boolean | 'conceal' | 'hide' | null;
export type ConcealOf = (isMainline: boolean) => (path: Tree.Path, node: Tree.Node) => Conceal;
