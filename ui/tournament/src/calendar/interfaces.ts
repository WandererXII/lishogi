export interface Tournament {
  [key: string]: any;
}
export interface Ctrl {
  data: {
    since: number | null;
    to: number | null;
    tournaments: Tournament[];
  };
}

export type Lanes = Array<Array<Tournament>>;
