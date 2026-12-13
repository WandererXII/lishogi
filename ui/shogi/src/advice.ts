import { i18n, i18nFormat } from 'i18n';

// Translates the `i18n{key;arg1;arg2}` placeholders used by server advice comments (Advice.makeComment)
export function replaceI18nPatterns(input: string): string {
  return input.replace(/i18n\{([^}]+)\}/g, (_, content: string) => {
    const parts = content
      .split(';')
      .map(part => part.trim())
      .filter(Boolean);
    const [key, ...params] = parts;
    return translateAdviceComment(key as any, params);
  });
}

function translateAdviceComment(key: I18nKeyBasic | I18nKeyInterpolate, params: string[]) {
  switch (key) {
    case 'inaccuracy':
      return i18n('inaccuracy');
    case 'mistake':
      return i18n('mistake');
    case 'blunder':
      return i18n('blunder');
    case 'dotSymbol':
      return i18n('dotSymbol');
    case 'mateCreatedDescription':
      return i18n('mateCreatedDescription');
    case 'mateDelayedDescription':
      return i18n('mateDelayedDescription');
    case 'mateLostDescription':
      return i18n('mateLostDescription');
    case 'bestMoveWasX':
      return i18nFormat('bestMoveWasX', ...params);
    default:
      return key;
  }
}

const judgementClasses: Record<string, string> = {
  '?!': 'inaccuracy',
  '?': 'mistake',
  '??': 'blunder',
};

// Judgement class of a server advice comment: from its prefix for cp advice,
// from the move's judgement glyph for mate advice (its text has no judgement)
export function adviceCommentClass(
  text: string,
  glyphs: Tree.Glyph[] | undefined,
): string | undefined {
  if (text.startsWith('i18n{inaccuracy;}')) return 'inaccuracy';
  else if (text.startsWith('i18n{mistake;}')) return 'mistake';
  else if (text.startsWith('i18n{blunder;}')) return 'blunder';
  else if (/^i18n\{mate(Created|Lost)Description;\}/.test(text))
    return glyphs?.map(g => judgementClasses[g.symbol]).find(c => !!c);
  return;
}
