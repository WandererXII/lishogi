import type { EngineCode } from 'shogi/engine-name';

export interface GameData {
  game: Game;
  player: Player;
  opponent: Player;
  spectator?: boolean;
  tournament?: Tournament;
  simul?: Simul;
  takebackable?: boolean;
  moretimeable?: boolean;
  clock?: Clock;
  correspondence?: CorrespondenceClock;
}

interface Game {
  id: string;
  status: Status;
  player: Color;
  plies: number;
  startedAtPly?: number;
  startedAtStep?: number;
  source: Source;
  variant: Variant;
  winner?: Color;
  moveCentis?: number[];
  corresMoveTimes?: (number | null)[]; // seconds, null if not measured
  turnMillis?: number; // spent on the current turn when the JSON was made
  initialSfen?: string;
  importedBy?: string;
  boosted?: boolean;
  rematch?: string;
  postGameStudy?: string;
  rated?: boolean;
  perf: string;
  isProMode?: boolean;
  illegalUsi?: Usi;
  createdAt?: number;
}

export interface AnalyseGame {
  id: string;
  status: Status;
  player: Color;
  plies: number;
  startedAtPly: number;
  startedAtStep: number;
  source: Source;
  variant: Variant;
  winner?: Color;
  moveCentis?: number[];
  corresMoveTimes?: (number | null)[]; // seconds, null if not measured
  byoEntry?: { sente?: number; gote?: number };
  initialSfen?: string;
  importedBy?: string;
  perf: string;
  rated?: boolean;
  lastMove?: Usi;
  illegalUsi?: Usi;
}

export interface Status {
  id: StatusId;
  name: StatusName;
}

export type StatusName =
  | 'created'
  | 'started'
  | 'paused'
  | 'aborted'
  | 'mate'
  | 'resign'
  | 'stalemate'
  | 'tryRule'
  | 'impasse27'
  | 'perpetualCheck'
  | 'repetition'
  | 'royalsLost'
  | 'bareKing'
  | 'check'
  | 'timeout'
  | 'draw'
  | 'outoftime'
  | 'noStart'
  | 'cheat'
  | 'illegalMove'
  | 'unknownFinish';

export type StatusId = number;

export interface Player {
  id: string;
  name: string;
  color: Color;
  user?: PlayerUser;
  spectator?: boolean;
  proposingTakeback?: boolean;
  offeringRematch?: boolean;
  offeringDraw?: boolean;
  lastDrawOffer?: number; // ply, only for the player
  offeringPause?: boolean;
  offeringResume?: boolean;
  sealedUsi?: Usi; // only for the player who played it
  ai?: number;
  aiCode?: EngineCode;
  onGame: boolean;
  gone: number | boolean;
  isGone?: boolean; // from the round JSON, the socket updates `gone`
  blurs?: Blurs;
  ratingDiff?: number;
  rating?: number;
  provisional?: string;
  berserk?: boolean;
  version: number;
}

interface TournamentRanks {
  sente: number;
  gote: number;
}

interface Tournament {
  id: string;
  berserkable: boolean;
  format: 'arena' | 'robin' | 'organized';
  ranks?: TournamentRanks;
  running?: boolean;
  nbSecondsForFirstMove?: number;
  top?: TourPlayer[];
  team?: Team;
}

export interface TourPlayer {
  n: string; // name
  s: number; // score
  t?: string; // title
  f: boolean; // fire
  w: boolean; // withdraw
}

export interface Team {
  name: string;
}

export interface Simul {
  id: string;
  name: string;
  hostId: string;
  nbPlaying: number;
}

export interface Clock {
  running: boolean;
  initial: number;
  increment: number;
  byoyomi: number;
}
interface CorrespondenceClock {
  daysPerTurn: number;
  increment: number;
  sente: number;
  gote: number;
}

export type Source = 'import' | 'lobby' | 'friend' | 'ai' | 'tournament' | 'api';

interface PlayerUser {
  id: string;
  online: boolean;
  username: string;
  patron?: boolean;
  tosViolation?: boolean;
  title?: string;
  countryCode?: string;
  perfs: {
    [key: string]: Perf;
  };
}

interface Perf {
  games: number;
  rating: number;
  rd: number;
  prog: number;
  prov?: boolean;
}

interface Blurs {
  nb: number;
  percent: number;
}
