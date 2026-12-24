import { existsSync } from 'node:fs';
import * as fs from 'node:fs/promises';
import * as path from 'node:path';
import { glob } from '@build/helpers/glob';
import type { Project } from '@build/helpers/workspace-packages';
import { generateColorMixVariables } from './generators/color-mix.js';
import { generateScssCssMap } from './generators/scss-css-map.js';
import { generateThemeVariables } from './generators/theme.js';
import { extractFromFile } from './parsers/extractor.js';
import { parseThemes } from './parsers/theme.js';

type CssVariableBuilder = {
  isGenerated: (filepath: string) => boolean;
  // both return the generated files they wrote
  build: () => Promise<string[]>;
  update: (filepaths: string[], regenerate: boolean) => Promise<string[]>;
};

export async function createCssVariableBuilder(
  rootDir: string,
  pkgs: Project[],
): Promise<CssVariableBuilder> {
  const themeDir = path.join(
    pkgs.find(p => p.manifest.name === 'common')!.rootDirRealPath,
    'style/theme',
  );
  const outDir = path.join(themeDir, 'generated');
  const isGenerated = (filepath: string) => path.normalize(filepath).startsWith(outDir + path.sep);

  await fs.rm(outDir, { recursive: true, force: true });
  await fs.mkdir(outDir, { recursive: true });

  const allFiles = await glob(pkgs.map(p => path.join(p.rootDirRealPath, '/style/**/*.scss')));
  const extractedByFile = new Map<string, Set<string>>();
  for (const f of allFiles.filter(f => !isGenerated(f))) {
    extractedByFile.set(path.normalize(f), await extractFromFile(f));
  }

  let stale = true;

  const build = async () => {
    stale = true;
    await fs.mkdir(outDir, { recursive: true });
    const byThemeVaribles = await parseThemes(themeDir);

    const allExtracted = new Set<string>();
    for (const values of extractedByFile.values()) {
      for (const value of values) {
        allExtracted.add(value);
      }
    }
    const extractedSorted = Array.from(allExtracted).toSorted();

    const written = [
      ...(await generateScssCssMap(rootDir, byThemeVaribles, extractedSorted, outDir)),
      ...(await generateThemeVariables(rootDir, byThemeVaribles, extractedSorted, outDir)),
      ...(await generateColorMixVariables(rootDir, extractedSorted, outDir)),
    ];
    stale = false;
    if (written.length) console.log('Generated theme variables');
    return written;
  };

  const update = async (filepaths: string[], regenerate: boolean) => {
    if (regenerate) stale = true;
    for (const filepath of filepaths) {
      const newExtracted = await extractFromFile(filepath);
      const oldExtracted = extractedByFile.get(filepath) || new Set();
      const isSameSet =
        oldExtracted.size === newExtracted.size &&
        [...oldExtracted].every(x => newExtracted.has(x));

      if (!isSameSet || filepath.includes(themeDir)) stale = true;
      if (existsSync(filepath)) extractedByFile.set(filepath, newExtracted);
      else extractedByFile.delete(filepath);
    }
    return stale ? build() : [];
  };

  return {
    isGenerated,
    build,
    update,
  };
}
