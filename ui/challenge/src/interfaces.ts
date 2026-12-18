export interface ChallengeOpts {
  data?: ChallengeData;
  show(): void;
  setCount(nb: number): void;
}

export interface Ctrl {
  update(data: ChallengeData): void;
  data(): ChallengeData;
  decline(id: string): void;
  cancel(id: string): void;
  onRedirect(): void;
  redirecting(): boolean;
}

type ChallengeStatus = 'created' | 'offline' | 'canceled' | 'declined' | 'accepted';
export type ChallengeDirection = 'in' | 'out';
export interface ChallengeUser {
  id: string;
  name: string;
  rating: number;
  provisional?: boolean;
  title?: string | null;
  online?: boolean;
  patron?: boolean;
  countryCode?: string;
  lag?: number;
}

export interface TimeControl {
  type: 'clock' | 'correspondence' | 'unlimited';
  show?: string;
  daysPerTurn?: number;
  limit?: number;
  increment?: number;
}

export interface Challenge {
  id: string;
  direction: ChallengeDirection;
  status: ChallengeStatus;
  challenger?: ChallengeUser | null;
  destUser?: ChallengeUser | null;
  variant: Variant;
  initialSfen?: Sfen;
  rated: boolean;
  proMode?: boolean;
  timeControl: TimeControl;
  color: Color | 'random';
  perf: {
    icon: string;
    name: string;
  };
  tourInfo?: {
    tourId: string;
    tourName?: string;
    arrId: string;
    arrName?: string;
  };
}

export interface ChallengeData {
  in: Array<Challenge>;
  out: Array<Challenge>;
}
