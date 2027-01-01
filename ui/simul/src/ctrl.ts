import { idleTimer } from 'common/timings';
import * as status from 'game/status';
import type { Applicant, Pairing, SimulData, SimulOpts } from './interfaces';
import { updateSide } from './side';
import { makeSocket, type SimulSocket } from './socket';
import xhr from './xhr';

// a button often turns into its opposite under the pointer (accept/decline, join/withdraw),
// so clicks are ignored for this long after the change
const lockMs = 700;

export default class SimulCtrl {
  data: SimulData;
  socket: SimulSocket;
  loader?: 'join' | 'withdraw' | 'start';
  modal?: 'variant' | 'start';
  leftOut = false; // joined, but the simul started without them
  private lockedUntil = new Map<string, number>();

  constructor(
    readonly opts: SimulOpts,
    readonly redraw: Redraw,
  ) {
    this.data = opts.data;
    this.data.pairings = this.sortPairings(this.data.pairings);
    this.socket = makeSocket(this);
    if (this.createdByMe() && this.data.isCreated) this.setupCreatedHost();
  }

  private setupCreatedHost = () => {
    // turn on round's auto-switch for the host, unless it was set either way before
    if (window.lishogi.storage.get('move-on') === null) window.lishogi.storage.set('move-on', '1');
    let hostIsAround = true;
    idleTimer(
      15 * 60 * 1000,
      () => {
        hostIsAround = false;
      },
      () => {
        hostIsAround = true;
      },
    );
    setInterval(() => {
      if (this.data.isCreated && hostIsAround) xhr.ping(this.data.id);
    }, 10 * 1000);
  };

  reload = (data: SimulData): void => {
    const prev = this.data;
    if (prev.isCreated && data.isCreated) this.lockChanged(prev.applicants, data.applicants);
    if (prev.isCreated && !data.isCreated) {
      this.leftOut = this.applicantsContainsMe();
      this.modal = undefined;
    }

    this.data = {
      ...data,
      team: prev.team, // reload data does not contain the team anymore
      pairings: prev.pairings.length
        ? keepOrder(prev.pairings, data.pairings)
        : this.sortPairings(data.pairings),
    };
    this.loader = undefined;
    if (prev.isCreated !== data.isCreated || prev.isFinished !== data.isFinished) updateSide(this);
  };

  setSfen = (gameId: string, sfen: Sfen, lastMove: Usi): void => {
    const game = this.data.pairings.find(p => p.game.id === gameId)?.game;
    if (!game) return;
    game.sfen = sfen;
    game.lastMove = lastMove;
    this.redraw();
  };

  clear = (): void => {
    this.loader = undefined;
    this.redraw();
  };

  decide = (userId: string, accept: boolean): void =>
    this.once(userId, () => (accept ? xhr.accept : xhr.reject)(userId)(this.data.id));

  acceptRandom = (userId: string): void => this.once('random', () => this.decide(userId, true));

  join = (variant: VariantKey): void =>
    this.once('me', () => {
      this.modal = undefined;
      this.loader = 'join';
      this.redraw();
      return xhr.join(this, variant);
    });

  withdraw = (): void =>
    this.once('me', () => {
      this.loader = 'withdraw';
      this.redraw();
      return xhr.withdraw(this);
    });

  start = (): void => {
    if (this.loader === 'start') return;
    this.modal = undefined;
    this.loader = 'start';
    this.redraw();
    xhr.start(this.data.id).then(this.clear);
  };

  openModal = (modal: 'variant' | 'start'): void => {
    this.modal = modal;
    this.lock('modal');
    this.redraw();
  };

  closeModal = (): void => {
    // the second half of a double click lands on the overlay
    if (this.isLocked('modal')) return;
    this.modal = undefined;
    this.redraw();
  };

  private once = (key: string, action: () => unknown): void => {
    if (this.isLocked(key)) return;
    this.lockedUntil.set(key, Number.POSITIVE_INFINITY);
    const unlock = () => this.lockedUntil.set(key, Date.now() + lockMs);
    Promise.resolve(action()).then(unlock, unlock);
  };

  private isLocked = (key: string): boolean => Date.now() < (this.lockedUntil.get(key) || 0);

  private lock = (key: string): void => {
    this.lockedUntil.set(key, Math.max(Date.now() + lockMs, this.lockedUntil.get(key) || 0));
  };

  // the new state can arrive later than the response to the click
  private lockChanged = (prev: Applicant[], next: Applicant[]): void => {
    const states = new Map(prev.map(a => [a.player.id, a.accepted]));
    next.forEach(a => {
      const before = states.get(a.player.id);
      if (before !== undefined && before !== a.accepted) this.lock(a.player.id);
    });
    const hasMe = (as: Applicant[]) => as.some(a => a.player.id === this.opts.userId);
    if (hasMe(prev) !== hasMe(next)) this.lock('me');
  };

  // own game first, then the ones waiting for the host (for the host) and the ones still played
  private sortPairings = (pairings: Pairing[]): Pairing[] => {
    const weight = (p: Pairing) => {
      if (this.isMyPairing(p)) return 0;
      if (this.data.isFinished) return 1;
      if (p.game.status >= status.ids.aborted) return 3;
      return this.createdByMe() && this.isHostTurn(p) ? 1 : 2;
    };
    return [...pairings].sort((a, b) => weight(a) - weight(b));
  };

  teamBlock = (): boolean => !!this.data.team && !this.data.team.isIn;
  createdByMe = (): boolean => this.opts.userId === this.data.host.id;
  candidates = (): Applicant[] => this.data.applicants.filter(a => !a.accepted);
  accepted = (): Applicant[] => this.data.applicants.filter(a => a.accepted);
  acceptedContainsMe = (): boolean => this.accepted().some(a => a.player.id === this.opts.userId);
  applicantsContainsMe = (): boolean =>
    this.candidates().some(a => a.player.id === this.opts.userId);
  containsMe = (): boolean => this.applicantsContainsMe() || this.acceptedContainsMe();
  isMyPairing = (p: Pairing): boolean => p.player.id === this.opts.userId;
  isHostTurn = (p: Pairing): boolean =>
    (p.game.sfen.split(' ')[1] === 'w' ? 'gote' : 'sente') === p.hostColor;
}

// boards must not swap places while someone is watching them
const keepOrder = (prev: Pairing[], next: Pairing[]): Pairing[] => {
  const index = new Map(prev.map((p, i) => [p.game.id, i]));
  return [...next].sort(
    (a, b) => (index.get(a.game.id) ?? prev.length) - (index.get(b.game.id) ?? prev.length),
  );
};
