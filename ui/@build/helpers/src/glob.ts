import fg, { type Options, type Pattern } from 'fast-glob';

// fast-glob requires forward slashes in patterns, but path.join() yields
// backslashes on Windows, so without normalising nothing matches at all.
const toGlobPattern = (p: Pattern): Pattern => (typeof p === 'string' ? p.replace(/\\/g, '/') : p);

export function glob(source: Pattern | Pattern[], options?: Options): Promise<string[]> {
  return fg(Array.isArray(source) ? source.map(toGlobPattern) : toGlobPattern(source as Pattern), {
    absolute: true,
    ignore: ['**/node_modules/**'],
    ...options,
  });
}
