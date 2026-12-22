export interface SimulOpts {
  data: SimulData;
  userId: string | null;
  side: HTMLElement;
  socketVersion: number;
  chat: any;
}

export interface SimulData {
  id: string;
  name: string;
  isCreated: boolean;
  isRunning: boolean;
  isFinished: boolean;
  text: string;
  host: Host;
  variants: VariantKey[];
  applicants: Applicant[];
  pairings: Pairing[];
  proverb?: Proverb;
  team?: Team;
  isFull?: boolean;
}

interface Team {
  name: string;
  isIn: boolean;
}

export interface SimulUser extends LightUser {
  rating: number;
  provisional?: boolean;
  countryCode?: string;
}

export interface Player extends SimulUser {
  variant: VariantKey;
}

interface Host extends SimulUser {
  gameId?: string;
}

export interface Applicant {
  player: Player;
  accepted: boolean;
}

export interface Pairing {
  player: { name: string };
  hostColor: Color;
  game: Game;
}

interface Game {
  id: string;
  status: number;
  variant: VariantKey;
  sfen: string;
  lastMove: string;
  orient: Color;
  winner?: Color;
}
