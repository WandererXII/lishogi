#!/usr/bin/env node

// Checks translation/source and translation/dest, exits with 1 if there are any errors.
// Rules follow what consumes the files:
//  - server: project/MessageCompiler.scala, modules/i18n/src/main/Translation.scala
//  - ui: ui/@build/i18n/src/parser/xml.ts, ui/common/src/i18n.ts

import { readdir, readFile } from 'node:fs/promises';
import * as path from 'node:path';
import { parseStringPromise } from 'xml2js';

type Severity = 'error' | 'warning';

interface Problem {
  file: string;
  line: number;
  severity: Severity;
  message: string;
}

interface Text {
  line: number;
  raw: string; // as written in the file
  value: string; // after xml entities and \' \" are resolved, what users see
}

interface Entry {
  name: string;
  line: number;
  kind: 'string' | 'plurals';
  hasComment: boolean;
  forms: Map<string, Text>; // strings have a single 'other' form
}

interface TranslationFile {
  file: string;
  entries: Map<string, Entry>;
}

const baseFolder = path.join(import.meta.dirname, '../..');
const sourceFolder = path.join(baseFolder, 'translation/source');
const destFolder = path.join(baseFolder, 'translation/dest');
const uiLangsFile = path.join(baseFolder, 'ui/@build/i18n/src/constants.ts');

const sourceLang = 'en-GB';
const quantities = ['zero', 'one', 'two', 'few', 'many', 'other'];
const allowedAttributes: Record<string, string[]> = {
  resources: [],
  string: ['name', 'comment'],
  plurals: ['name', 'comment'],
  item: ['quantity'],
};
const maxLiteralBytes = 65535; // jvm limit for a string constant

const problems: Problem[] = [];

function report(severity: Severity, file: string, line: number, message: string): void {
  problems.push({ file: path.relative(baseFolder, file), line, severity, message });
}
const error = (file: string, line: number, message: string): void =>
  report('error', file, line, message);
const warning = (file: string, line: number, message: string): void =>
  report('warning', file, line, message);

// Xml

const attributeRegex = /([^\s=]+)\s*=\s*("[^"]*"|'[^']*')/g;
const tokenRegex =
  /<!--[\s\S]*?-->|<!\[CDATA\[[\s\S]*?\]\]>|<\?[\s\S]*?\?>|<![^>]*>|<\/?[^\s<>/!?]+(?:\s+[^\s=<>]+\s*=\s*(?:"[^"]*"|'[^']*'))*\s*\/?>|[^<]+/y;

const entities: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };

function decode(raw: string): string {
  return raw
    .replace(/&(\w+);/g, (match, name: string) => entities[name] ?? match)
    .replaceAll("\\'", "'")
    .replaceAll('\\"', '"');
}

async function parseFile(file: string): Promise<TranslationFile | undefined> {
  const bytes = await readFile(file);
  let xml: string;
  try {
    xml = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(bytes);
  } catch {
    error(file, 1, 'not valid UTF-8');
    return;
  }

  if (xml.startsWith('\uFEFF')) error(file, 1, 'starts with a byte order mark');
  if (!/^\uFEFF?<\?xml [^>]*encoding=["']utf-8["'][^>]*\?>/i.test(xml))
    error(file, 1, 'should start with <?xml version="1.0" encoding="utf-8"?>');
  // MessageCompiler.isFileEmpty reads the second line, sbt crashes without it
  if (xml.trimEnd().split('\n').length < 2) error(file, 1, 'needs at least two lines');

  try {
    await parseStringPromise(xml.replace(/^\uFEFF/, ''));
  } catch (e) {
    const [reason, line] = String((e as Error).message).split('\n');
    error(file, Number(line?.match(/\d+/)?.[0] ?? 0) + 1, `invalid xml: ${reason}`);
    return;
  }

  return { file, entries: parseEntries(file, xml) };
}

// The file is known to be well-formed here
function parseEntries(file: string, xml: string): Map<string, Entry> {
  const entries = new Map<string, Entry>();
  const open: string[] = [];
  let entry: Entry | undefined;
  let quantity = 'other';
  let text: Text | undefined;
  let line = 1;

  const closeElement = (): void => {
    const tag = open.pop();
    if (text && (tag === 'string' || tag === 'item')) {
      text.value = decode(text.raw);
      if (entry?.forms.has(quantity))
        error(file, text.line, `${entry.name}: duplicate quantity "${quantity}"`);
      entry?.forms.set(quantity, text);
      text = undefined;
    }
    if (entry && (tag === 'string' || tag === 'plurals')) {
      if (entries.has(entry.name)) error(file, entry.line, `${entry.name}: duplicate key`);
      if (!entry.forms.size) error(file, entry.line, `${entry.name}: plurals without any item`);
      entries.set(entry.name, entry);
      entry = undefined;
    }
  };

  tokenRegex.lastIndex = xml.startsWith('\uFEFF') ? 1 : 0;
  while (tokenRegex.lastIndex < xml.length) {
    const token = tokenRegex.exec(xml)?.[0];
    if (!token) {
      error(file, line, 'invalid xml: malformed tag');
      break;
    }

    // xml2js accepts html entities, the server doesn't and skips the whole file
    if (!token.startsWith('<!')) {
      for (const [entity, name] of token.matchAll(/&([a-z]\w*);/gi))
        if (!Object.hasOwn(entities, name)) error(file, line, `unknown xml entity ${entity}`);
    }

    if (token.startsWith('<!--') || (token.startsWith('<?xml ') && line === 1)) {
      // fine
    } else if (/^<[!?]/.test(token)) {
      error(file, line, `unsupported xml: ${token.slice(0, 30)}`);
    } else if (token.startsWith('</')) {
      closeElement();
    } else if (token.startsWith('<')) {
      const tag = token.match(/^<([^\s/>]+)/)![1];
      const parent = open.at(-1);
      const expectedParent = { resources: undefined, item: 'plurals' }[tag] ?? 'resources';
      if (!allowedAttributes[tag])
        error(file, line, `unexpected element <${tag}>, escape < as &lt; if it is a text`);
      else if (tag === 'resources' ? open.length : parent !== expectedParent)
        error(file, line, `<${tag}> can't be inside <${parent ?? 'nothing'}>`);

      const attributes = new Map<string, string>();
      for (const [, name, quoted] of token.matchAll(attributeRegex)) {
        if (attributes.has(name)) error(file, line, `duplicate attribute ${name}`);
        if (quoted.includes('<')) error(file, line, `unescaped < in attribute ${name}`);
        if (allowedAttributes[tag] && !allowedAttributes[tag].includes(name))
          error(file, line, `unexpected attribute ${name} on <${tag}>`);
        attributes.set(name, quoted.slice(1, -1));
      }

      if (tag === 'string' || tag === 'plurals') {
        const name = attributes.get('name') ?? '';
        // ends up in scala and ts source code
        if (!/^\w+(\.\w+)*$/.test(name)) error(file, line, `invalid key name "${name}"`);
        const hasComment = !!attributes.get('comment')?.trim();
        entry = { name, line, kind: tag, hasComment, forms: new Map() };
      }
      if (tag === 'item') {
        quantity = attributes.get('quantity') ?? '';
        if (!quantities.includes(quantity))
          error(file, line, `${entry?.name}: invalid quantity "${quantity}"`);
      } else quantity = 'other';
      if (tag === 'string' || tag === 'item') text = { line, raw: '', value: '' };

      open.push(tag);
      if (token.endsWith('/>')) closeElement();
    } else if (text) text.raw += token;
    else if (token.trim()) error(file, line, `text outside of a string: ${token.trim()}`);

    line += token.split('\n').length - 1;
  }

  return entries;
}

// Text

function lintText(file: string, lang: string, label: string, { line, raw, value }: Text): void {
  const err = (message: string): void => error(file, line, `${label}: ${message}`);

  if (!value.trim()) err('empty text');

  // only \' and \" are unescaped, other backslashes are shown to users
  const escapes = raw.replace(/\\['"]/g, '').match(/\\.?/gs);
  if (escapes) err(`stray backslash ${[...new Set(escapes)].map(e => `"${e}"`).join(', ')}`);

  // the ui parser doesn't decode these
  const numericEntity = raw.match(/&#\w+;/);
  if (numericEntity) err(`use the character itself instead of ${numericEntity[0]}`);
  const doubleEscaped = raw.match(/&amp;#?\w+;/);
  if (doubleEscaped) err(`double escaped entity ${doubleEscaped[0]}`);

  // MessageCompiler puts texts between triple quotes
  if (value.includes('"""')) err('three quotes in a row break generated scala code');
  if (Buffer.byteLength(value) > maxLiteralBytes) err('too long for a scala string literal');

  // control characters, bidi embeddings/overrides, word joiner, bom, replacement character
  const invisible = value.match(
    // biome-ignore lint/suspicious/noControlCharactersInRegex: that's what we look for
    /[\u0000-\u0008\u000B-\u001F\u007F-\u009F\u202A-\u202E\u2060\uFEFF\uFFFD]/,
  );
  if (invisible) {
    const code = invisible[0].charCodeAt(0).toString(16).toUpperCase().padStart(4, '0');
    err(`suspicious invisible or broken character U+${code}`);
  }

  // thai has no spaces between words and uses it for line breaks
  if (value.includes('\u200B') && lang !== 'th-TH') err('zero width space');

  if (/<\/?[a-z][^<>]*>/i.test(value))
    warning(file, line, `${label}: html is escaped and will be shown as text`);
}

// Placeholders

const placeholderRegex = /%%|%(?:([1-9])\$)?s/g;

// argument index -> number of occurrences
function placeholders(value: string): Map<number, number> {
  const args = new Map<number, number>();
  let next = 1;
  for (const [match, position] of value.matchAll(placeholderRegex)) {
    if (match === '%%') continue;
    const arg = position ? Number(position) : next++;
    args.set(arg, (args.get(arg) ?? 0) + 1);
  }
  return args;
}

function lintPercents(file: string, label: string, text: Text, formatted: boolean): void {
  const { line, value } = text;
  const matches = [...value.matchAll(placeholderRegex)].map(m => m[0]);
  if (matches.includes('%s') && matches.some(m => m.includes('$')))
    error(file, line, `${label}: mixes %s and %1$s placeholders`);
  // String.format is only called when there are arguments
  if (formatted) {
    const rest = value.replace(placeholderRegex, '\0').match(/%[^\0]{0,3}/);
    if (rest)
      error(file, line, `${label}: invalid placeholder "${rest[0]}", write a literal % as %%`);
  } else if (matches.includes('%%'))
    error(file, line, `${label}: %% is shown as is in texts without placeholders, use %`);
}

const isFormatted = (entry: Entry): boolean =>
  [...entry.forms.values()].some(t => placeholders(t.value).size > 0);

// Plurals

interface PluralRules {
  known: Set<string>;
  counts: Map<string, number>; // quantity -> how many whole numbers use it
}

const pluralRulesCache = new Map<string, PluralRules>();
function pluralRules(lang: string): PluralRules {
  let rules = pluralRulesCache.get(lang);
  if (!rules) {
    const intl = new Intl.PluralRules(lang);
    const counts = new Map<string, number>();
    for (let i = 0; i <= 200; i++) {
      const q = intl.select(i);
      counts.set(q, (counts.get(q) ?? 0) + 1);
    }
    rules = { known: new Set(intl.resolvedOptions().pluralCategories), counts };
    pluralRulesCache.set(lang, rules);
  }
  return rules;
}

function lintQuantities(file: string, lang: string, entry: Entry): void {
  if (entry.kind !== 'plurals') return;
  const { known, counts } = pluralRules(lang);
  const missing = [...counts.keys()].filter(q => !entry.forms.has(q));
  if (missing.length)
    error(file, entry.line, `${entry.name}: missing quantity ${missing.join(', ')}`);
  for (const [quantity, { line }] of entry.forms) {
    if (quantities.includes(quantity) && !known.has(quantity))
      warning(file, line, `${entry.name}: quantity "${quantity}" is never used in ${lang}`);
  }
}

// Files

const formLabel = (entry: Entry, quantity: string): string =>
  entry.kind === 'plurals' ? `${entry.name} (${quantity})` : entry.name;

function lintEntry(file: string, lang: string, entry: Entry, formatted: boolean): void {
  lintQuantities(file, lang, entry);
  for (const [quantity, text] of entry.forms) {
    const label = formLabel(entry, quantity);
    lintText(file, lang, label, text);
    lintPercents(file, label, text, formatted);
  }
}

function lintAgainstSource(file: string, lang: string, source: Entry, dest: Entry): void {
  const sourceOther = source.forms.get('other');
  if (!sourceOther) return; // reported for the source
  const expected = placeholders(sourceOther.value);

  for (const [quantity, { line, value }] of dest.forms) {
    const label = formLabel(dest, quantity);
    const actual = placeholders(value);

    const unknown = [...actual.keys()].filter(arg => !expected.has(arg));
    if (unknown.length)
      error(file, line, `${label}: placeholder ${unknown.join(', ')} is not in source`);

    const missing = [...expected.keys()].filter(arg => !actual.has(arg));
    // "One game" is fine if the form is for a single number
    const canOmitCount = dest.kind === 'plurals' && pluralRules(lang).counts.get(quantity) === 1;
    if (missing.length > (canOmitCount ? 1 : 0))
      error(file, line, `${label}: missing placeholder ${missing.join(', ')} from source`);

    // the ui only replaces the first one
    const repeated = [...actual].filter(([arg, n]) => n > (expected.get(arg) ?? n));
    if (repeated.length)
      error(file, line, `${label}: repeated placeholder ${repeated.map(r => r[0]).join(', ')}`);

    for (const [side, regex] of [
      ['leading', /^\s/],
      ['trailing', /\s$/],
    ] as const) {
      if (regex.test(value) !== regex.test(sourceOther.value))
        warning(file, line, `${label}: ${side} whitespace differs from source`);
    }
  }
}

function lintSource(source: TranslationFile): void {
  for (const entry of source.entries.values()) {
    lintEntry(source.file, sourceLang, entry, isFormatted(entry));
    if (!entry.hasComment)
      warning(source.file, entry.line, `${entry.name}: no comment for translators`);
  }
}

function lintDest(lang: string, source: TranslationFile, dest: TranslationFile): void {
  for (const [name, sourceEntry] of source.entries) {
    const entry = dest.entries.get(name);
    if (!entry) error(dest.file, 1, `${name}: missing, it is in source`);
    else if (entry.kind !== sourceEntry.kind)
      error(dest.file, entry.line, `${name}: is <${entry.kind}>, source has <${sourceEntry.kind}>`);
    else {
      lintEntry(dest.file, lang, entry, isFormatted(sourceEntry));
      lintAgainstSource(dest.file, lang, sourceEntry, entry);
    }
  }
  for (const [name, entry] of dest.entries) {
    if (!source.entries.has(name)) error(dest.file, entry.line, `${name}: not in source`);
  }
}

async function readLangs(): Promise<string[]> {
  const constants = await readFile(uiLangsFile, 'utf8');
  const langs = [...constants.matchAll(/'([a-z]{2,3}-[A-Z]{2})'/g)].map(m => m[1]);
  if (!langs.length) throw new Error(`No languages found in ${uiLangsFile}`);
  return langs.filter(l => l !== sourceLang);
}

async function main(): Promise<void> {
  const langs = await readLangs();
  const sourceFiles = (await readdir(sourceFolder)).sort();
  const categories = sourceFiles.filter(f => f.endsWith('.xml')).map(f => path.basename(f, '.xml'));
  if (!categories.length) throw new Error(`No translations found in ${sourceFolder}`);

  for (const file of sourceFiles) {
    if (!file.endsWith('.xml')) error(path.join(sourceFolder, file), 1, 'not an xml file');
  }
  for (const dir of await readdir(destFolder)) {
    if (!categories.includes(dir))
      error(path.join(destFolder, dir), 1, `no matching translation/source/${dir}.xml`);
  }

  for (const category of categories) {
    const source = await parseFile(path.join(sourceFolder, `${category}.xml`));
    if (source) lintSource(source);

    const folder = path.join(destFolder, category);
    const destFiles = await readdir(folder).catch(() => [] as string[]);
    for (const file of destFiles) {
      if (!langs.some(lang => file === `${lang}.xml`))
        error(path.join(folder, file), 1, `not a language from ${path.basename(uiLangsFile)}`);
    }
    for (const lang of langs) {
      const file = path.join(folder, `${lang}.xml`);
      if (!destFiles.includes(`${lang}.xml`)) {
        error(file, 1, 'file is missing');
        continue;
      }
      const dest = await parseFile(file);
      if (source && dest) lintDest(lang, source, dest);
    }
  }

  problems.sort((a, b) => a.file.localeCompare(b.file) || a.line - b.line);
  for (const { file, line, severity, message } of problems)
    console.log(`${file}:${line} ${severity} ${message}`);

  const errors = problems.filter(p => p.severity === 'error').length;
  console.log(
    `Checked ${categories.length} source files in ${langs.length} languages: ` +
      `${errors} errors, ${problems.length - errors} warnings`,
  );
  if (errors) process.exitCode = 1;
}

try {
  await main();
} catch (e) {
  console.error('Error: ', e);
  process.exit(1);
}
