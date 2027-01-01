import type { ChallengeData } from 'challenge/interfaces';
import type { StatusId } from 'game/interfaces';

export interface BasePlayer {
  name: string;
  rating: number;
  provisional?: boolean;
  title?: string;
  countryCode?: string;
  patron?: boolean;
}

export interface ArenaPlayer extends BasePlayer {
  id: string;
  rank: number;
  score: number;
  sheet?: Sheet;
  withdraw?: boolean;
  kicked?: boolean;
  team?: string;
}

export interface ArrangementPlayer extends BasePlayer {
  id: string;
  score: number;
  magicScore: number;
  kicked?: boolean;
  withdraw?: boolean;
}

export type TourPlayer = ArenaPlayer | ArrangementPlayer;

interface Sheet {
  scores: (number | [number, number])[];
  total: number;
  fire?: boolean;
}

export interface Standing {
  failed?: boolean;
  page?: number;
  players: ArenaPlayer[] | ArrangementPlayer[];
  arrangements: Arrangement[];
}

export interface TournamentOpts {
  data: TournamentDataFull;
  userId: string | null;
  chat: any;
  challenges?: ChallengeData;
  classes: string;
  side: HTMLElement;
  faq: HTMLElement;
  desc: HTMLElement;
  playerManagementButton?: HTMLElement;
  teamEditButton?: HTMLElement;
  socketSend: Socket.Send;
}

export interface TournamentDataBase {
  nbPlayers: number;
  nbActivePlayers?: number;
  nbGames?: number; // arena, once started
  duels: any[];
  standing: Standing;
  isStarted?: boolean;
  isFinished?: boolean;
  isRecentlyFinished?: boolean;
  isClosed?: boolean;
  isFull?: boolean;
  candidatesOnly?: boolean;
  candidates?: LightUser[];
  denied?: LightUser[];
  isCandidate?: boolean;
  isDenied?: boolean;
  candidatesFull?: boolean;
  secondsToFinish?: number;
  secondsToStart?: number;
  me?: any;
  isBot?: boolean;
  featured?: Featured;
  podium?: Podium[];
  playerInfo?: PlayerInfo;
  pairingsClosed?: boolean;
  stats?: any;
  socketVersion?: number;
  teamStanding?: RankedTeam[];
  myTeam?: RankedTeam;
  duelTeams?: any;
}

export interface Podium extends ArenaPlayer {
  nb: SheetData;
  performance?: number;
}

interface SheetData {
  game: number;
  berserk: number;
  win: number;
}

export interface Featured {
  id: string;
  sfen: string;
  color: Color;
  lastMove: string;
  variant: VariantKey;
  sente: FeaturedPlayer;
  gote: FeaturedPlayer;
}

export interface FeaturedPlayer extends BasePlayer {
  rank: number;
  berserk?: boolean;
}

export interface TournamentDataFull extends TournamentDataBase {
  id: string;
  createdBy: string;
  coOrganizers?: string[];
  startsAt: string;
  system: 'arena' | 'robin' | 'organized';
  fullName: string;
  minutes: number;
  perf: {
    icon: string;
  };
  clock: TimeControl;
  berserkable?: boolean;
  maxGames?: number;
  verdicts?: any;
  schedule?: {
    freq: string;
  };
  private?: boolean;
  proverb?: Proverb;
  defender?: string; // shield
  animal?: {
    name: string;
    url: string;
  };
  teamBattle?: TeamBattle;
  description?: string;
}

interface TCRealTime {
  limit: number;
  byoyomi: number;
  increment: number;
}

interface TCCorres {
  days: number;
}

type TimeControl = TCRealTime | TCCorres;

export interface TeamBattle {
  teams: {
    [id: string]: string;
  };
  joinWith?: string[];
  nbLeaders: number;
  hasMoreThanTenTeams?: boolean;
}

export interface RankedTeam {
  id: string;
  rank: number;
  score: number;
  players: {
    user: LightUser;
    rating: number;
    provisional?: boolean;
    score: number;
  }[];
}

interface TeamInfoPlayer {
  name: string;
  rating: number;
  score: number;
  fire?: boolean;
  title?: string;
  countryCode?: string;
  provisional?: boolean;
}

type Page = ArenaPlayer[] | ArrangementPlayer[];

export interface Pages {
  [n: number]: Page;
}

export interface PageData {
  from: number;
  to: number;
  currentPageResults: Page;
  nbResults: number;
  nbPages: number;
}

export interface PlayerInfo {
  id?: string;
  player?: any;
  data?: any;
}
export interface TeamInfo {
  id: string;
  nbPlayers: number;
  rating: number;
  perf: number;
  score: number;
  topPlayers: TeamInfoPlayer[];
}

export interface Duel {
  id: string;
  p: [DuelPlayer, DuelPlayer];
}

export interface DuelPlayer {
  n: string; // name
  t?: string; // title
  cc?: string; // country code
  r: number; // rating, 0 if provisional
  k: number; // rank (tournament)
}

export interface DuelTeams {
  [userId: string]: string;
}

export interface Arrangement {
  id: string;
  user1?: ArrangementUser;
  user2?: ArrangementUser;
  name?: string;
  color?: Color;
  points?: Points;
  gameId?: string;
  prevGameIds?: string[];
  startedAt?: number;
  status?: StatusId;
  winner?: string;
  scheduledAt?: number;
  locked?: boolean;
}

export interface ArrangementUser {
  id: string;
  scheduledAt?: number;
}

export interface Points {
  w: number;
  d: number;
  l: number;
}

export type NewArrangement = Partial<Arrangement> & { origin?: Partial<Arrangement> };

export interface NewArrangementSettings {
  points?: Points;
}
