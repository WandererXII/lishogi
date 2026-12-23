import type LobbyController from './ctrl';
import type { Seek } from './interfaces';
import { withinRatingRange } from './util';

export function init(ctrl: LobbyController, seek: Seek): void {
  if (!seek.variant) seek.variant = 'standard';

  if (ctrl.data.me && seek.username.toLowerCase() === ctrl.data.me.username.toLowerCase())
    seek.action = 'cancel';
  else {
    const perfRating = seek.perf ? ctrl.ratings?.[seek.perf] : undefined;
    const withinRange = !perfRating || withinRatingRange(seek, perfRating.rating);
    if (!ctrl.isAnon && withinRange) seek.action = 'join';
    else seek.action = 'unjoinable';
  }
}

export function setSeeks(ctrl: LobbyController, seeks: Seek[]): void {
  seeks.forEach(s => {
    init(ctrl, s);
  });

  ctrl.reloadSeeks = false;
  ctrl.data.seeks = seeks;
  ctrl.redraw();
}

export function find(ctrl: LobbyController, id: string): Seek | undefined {
  return ctrl.data.seeks.find(s => s.id === id);
}
