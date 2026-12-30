import { capitalize } from 'common/string';

const i18nRecord: Record<string, string> = (window.lishogi as any).i18n || {};
const quantity: (c: number) => 'zero' | 'one' | 'two' | 'few' | 'many' | 'other' =
  (window.lishogi as any).quantity || (() => 'other');
const defaultQuantity = (o: number) => (o == 1 ? 'one' : 'other');

export const i18n = (key: I18nKeyBasic): string => {
  return i18nRecord[key] || key;
};

const interpolate = (str: string, args: any[]): string => {
  let next = 0;
  return str.replace(/%(?:(\d)\$)?s/g, (match, pos?: string) => {
    const i = pos ? Number(pos) - 1 : next++;
    return i < args.length ? String(args[i]) : match;
  });
};

export const i18nFormat = (key: I18nKeyInterpolate, ...args: any[]): string => {
  const str = i18nRecord[key];
  return str ? interpolate(str, args) : `${key} ${args.join(', ')}`;
};

// args can be at the start
export const i18nFormatCapitalized = (key: I18nKeyInterpolate, ...args: any[]): string => {
  const str = i18nRecord[key];
  return capitalize(str ? interpolate(str, args) : `${key} ${args.join(', ')}`);
};

const i18nPlural = (key: I18nKeyPlural, count: number, ...args: any[]): string => {
  const pluralKey = `${key}|${quantity(count)}`;
  const str =
    i18nRecord[pluralKey] || i18nRecord[`${key}|${defaultQuantity(count)}`] || i18nRecord[key];
  return str ? interpolate(str, args) : `${key} ${count} ${args.join(', ')}`;
};

let decimalFormat: Intl.NumberFormat | undefined;

export const i18nPluralSame = (key: I18nKeyPlural, count: number): string => {
  if (Number.isInteger(count)) return i18nPlural(key, count, count);
  // Select the plural with the number, localize only the displayed argument.
  decimalFormat ??= new Intl.NumberFormat(document.documentElement.lang || undefined, {
    useGrouping: false,
  });
  return i18nPlural(key, count, decimalFormat.format(count));
};

const vdomInterpolate = (str: string, args: any[]): string[] => {
  const segments = str.split(/(%(?:\d\$)?s)/g);
  for (let i = 1; i <= args.length; i++) {
    const pos = segments.indexOf(`%${i}$s`);
    if (pos !== -1) segments[pos] = args[i - 1];
  }
  for (let i = 0; i < args.length; i++) {
    const pos = segments.indexOf('%s');
    if (pos === -1) break;
    segments[pos] = args[i];
  }
  return segments;
};

export const i18nVdom = (key: I18nKeyInterpolate, ...args: any[]): string[] => {
  const str = i18nRecord[key];
  return str ? vdomInterpolate(str, args) : [key];
};

export const i18nVdomPlural = (key: I18nKeyPlural, count: number, ...args: any[]): string[] => {
  const pluralKey = `${key}|${quantity(count)}`;
  const str =
    i18nRecord[pluralKey] || i18nRecord[`${key}|${defaultQuantity(count)}`] || i18nRecord[key];
  return str ? vdomInterpolate(str, args) : [`${key} ${count}`];
};
