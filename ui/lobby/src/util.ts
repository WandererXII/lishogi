import { useJapanese } from 'common/common';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { colorName } from 'shogi/color-name';
import { findHandicap } from 'shogiops/handicaps';
import type { Hook, Seek } from './interfaces';

export function isHook(x: Seek | Hook): x is Hook {
  return 'clock' in x;
}

export function withinRatingRange(hs: Hook | Seek, rating: number): boolean {
  if (!hs.rr) return true;
  const [min, max] = hs.rr.split('-').map(Number);
  if (isNaN(min) || isNaN(max)) return true;
  return rating >= min && rating <= max;
}

export function timeText(hs: Hook | Seek): string {
  if (isHook(hs)) return hs.clock;
  return hs.days ? i18nPluralSame('nbDays', hs.days) : '∞';
}

export function usernameOf(hs: Hook | Seek): string | undefined {
  return isHook(hs) ? hs.u : hs.username;
}

export function isRated(hs: Hook | Seek): boolean {
  return isHook(hs) ? !!hs.ra : hs.mode === 1;
}

export function isAnonOffer(hs: Hook | Seek): boolean {
  return !hs.rating || !usernameOf(hs);
}

export function handicapName(hs: Hook | Seek): string | undefined {
  if (!hs.handicap) return;
  const hc = findHandicap({ rules: hs.variant, sfen: hs.handicap });
  return hc ? (useJapanese() ? hc.japaneseName : hc.englishName) : i18n('handicap');
}

export function handicapText(hs: Hook | Seek): string | undefined {
  const name = handicapName(hs);
  if (!name) return;
  const theirColor = isHook(hs) ? hs.c : hs.color;
  if (!theirColor) return name;
  const myColor: Color = theirColor === 'sente' ? 'gote' : 'sente';
  return `${name} - ${i18nFormat('youPlayAsX', colorName(myColor, true))}`;
}
