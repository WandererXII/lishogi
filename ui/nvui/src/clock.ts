import { i18n, i18nPluralSame } from 'i18n';

interface ClockSetup {
  initial: number;
  increment: number;
  byoyomi: number;
  periods?: number;
}

export function renderTimeControl(c: ClockSetup): string {
  const parts = [i18nPluralSame('nbMinutes', c.initial / 60)];
  if (c.increment) parts.push(`${i18n('increment')}: ${i18nPluralSame('nbSeconds', c.increment)}`);
  if (c.byoyomi)
    parts.push(
      `${i18n('byoyomi')}: ${i18nPluralSame('nbSeconds', c.byoyomi)}`,
      `${i18n('periods')}: ${c.periods ?? 1}`,
    );
  return parts.join(', ');
}
