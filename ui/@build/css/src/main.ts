import path from 'node:path';
import { glob } from '@build/helpers/glob';
import type { Changes } from '@build/helpers/watcher';
import { workspaceBuildConductor } from '@build/helpers/workspace-builder';
import type { Project } from '@build/helpers/workspace-packages';
import { createBuilder } from './builder.js';
import { createCssVariableBuilder } from './css-variables/builder.js';
import { createGraph } from './graph.js';

await workspaceBuildConductor('css', async (rootDir: string, pkgs: Project[], outdir: string) => {
  const builder = createBuilder(rootDir, pkgs, outdir);
  const cssVariableBuilder = await createCssVariableBuilder(rootDir, pkgs);
  // Sass can only resolve imports of generated partials once they exist.
  await cssVariableBuilder.build();
  const graph = createGraph(rootDir);

  const buildFilesFilter = (filepath: string) =>
    path.basename(path.dirname(filepath)) === 'build' && !path.basename(filepath).startsWith('_');

  return {
    all: async () => {
      const buildFiles = (
        await glob(pkgs.map(p => path.join(p.rootDirRealPath, '/**/style/build/*.scss')))
      ).filter(buildFilesFilter);

      await builder.build(buildFiles);
    },
    onChange: async (changes: Changes) => {
      const scss = [...changes.keys()].filter(filepath => filepath.endsWith('.scss'));
      const files = scss.filter(filepath => !cssVariableBuilder.isGenerated(filepath));
      const generatedTouched = files.length !== scss.length;
      if (!scss.length) return;

      if (files.length) console.log(`Change detected in: ${files.join(', ')}`);

      // importers of deleted files are only known before the graph is updated
      const impacted = new Set(files.flatMap(graph.impacted));

      const written = await cssVariableBuilder.update(files, generatedTouched);
      if (!files.length && !written.length) return;

      if (scss.some(filepath => changes.get(filepath) === 'rename')) graph.reinit();
      else files.forEach(graph.update);

      // generated files edited from outside may have broken any of their importers
      for (const file of [...files, ...(generatedTouched ? written : [])].flatMap(graph.impacted))
        impacted.add(file);

      if (written.length) {
        console.log('Rebuilding theme files');
        for (const file of await glob(path.join(rootDir, '/**/common/style/build/*.scss')))
          impacted.add(file);
      }

      await builder.build([...impacted].filter(buildFilesFilter));
    },
    stop: async () => {},
    watchPaths: ['style'],
  };
});
