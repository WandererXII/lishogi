import type { Hook, Seek, Sort, SortKey } from './interfaces';
import { isAnonOffer, isHook, isRated, usernameOf } from './util';

type Compare = (a: Hook | Seek, b: Hook | Seek) => number;

const time = (hs: Hook | Seek): number => (isHook(hs) ? hs.t : (hs.days ?? 365));
const modeOrder = (hs: Hook | Seek): number => (hs.handicap ? 2 : isRated(hs) ? 0 : 1);

const compares: Record<SortKey, Compare> = {
  rating: (a, b) => (b.rating ?? 0) - (a.rating ?? 0),
  player: (a, b) =>
    (usernameOf(a) ?? '').localeCompare(usernameOf(b) ?? '', undefined, { sensitivity: 'base' }),
  time: (a, b) => time(b) - time(a),
  mode: (a, b) => modeOrder(a) - modeOrder(b),
};

const sortKey = (sort: string): string => sort.replace(/-reverse$/, '');

export function isSort(s: string | null): s is Sort {
  return !!s && Object.keys(compares).includes(sortKey(s));
}

export function sortOffers<A extends Hook | Seek>(offers: A[], sort: Sort): void {
  const key = sortKey(sort) as SortKey;
  const direction = sort === key ? 1 : -1;
  const anonLast = key === 'rating' || key === 'player';
  offers.sort(
    (a, b) =>
      (anonLast ? Number(isAnonOffer(a)) - Number(isAnonOffer(b)) : 0) ||
      compares[key](a, b) * direction,
  );
}
