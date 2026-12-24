import { existsSync } from 'node:fs';
import fs from 'node:fs/promises';
import path from 'node:path';
import { getPackageFromPath, type Project } from '@build/helpers/workspace-packages';
import autoprefixer from 'autoprefixer';
import cssnano from 'cssnano';
import postcss from 'postcss';
import * as sass from 'sass-embedded';

interface Builder {
  build: (filepaths: Iterable<string>) => Promise<void>;
}

export function createBuilder(rootDir: string, pkgs: Project[], outdir: string): Builder {
  const isProd = process.argv.includes('--prod');

  const sassOptions: sass.Options<'async'> = {
    style: 'expanded',
    sourceMap: !isProd,
    loadPaths: [''].map(p => path.join(rootDir, p)),
    importers: [new sass.NodePackageImporter()],
  };

  // breaks source maps in dev...
  const postCssPlugins: postcss.AcceptedPlugin[] = !isProd
    ? []
    : [
        autoprefixer({ remove: false }),
        cssnano({
          disable: ['calc'],
          options: { discardComments: { removeAll: true } },
        }),
      ];
  const processor = postcss(postCssPlugins);

  const failed = new Set<string>();

  async function buildOne(compiler: sass.AsyncCompiler, filepath: string): Promise<void> {
    try {
      const sassResult = await compiler.compileAsync(filepath, sassOptions);
      const postCssResult = await processor.process(sassResult.css, { from: filepath });

      for (const warning of postCssResult.warnings()) {
        console.warn(warning.toString());
      }

      const pkg = getPackageFromPath(pkgs, filepath)!;
      const basename = path.basename(filepath, '.scss');
      const name = basename === 'main' ? pkg.manifest.name : `${pkg.manifest.name}.${basename}`;
      const outputPath = path.join(outdir, `${name}.${isProd ? 'min' : 'dev'}.css`);

      let res = postCssResult.css;
      if (!isProd && sassResult.sourceMap)
        res = res + '\n'.repeat(2) + createSourceMap(sassResult.sourceMap);

      await fs.writeFile(outputPath, res);
      failed.delete(filepath);
    } catch (e) {
      failed.add(filepath);
      console.error(e);
    }
  }

  return {
    build: async filepaths => {
      const files = [...new Set([...filepaths, ...failed])].filter(file => existsSync(file));
      failed.clear();
      if (files.length) {
        // One compiler per batch: compileAsync never settles once the sass process has exited.
        const compiler = await sass.initAsyncCompiler();
        try {
          await Promise.all(files.map(file => buildOne(compiler, file)));
        } finally {
          await compiler.dispose();
        }
      }
      console.log(
        `Compiled ${files.length - failed.size} scss files${failed.size ? `, ${failed.size} failed` : ''}`,
      );
    },
  };
}

function createSourceMap(sourceMap: Exclude<sass.CompileResult['sourceMap'], undefined>): string {
  const sm = JSON.stringify(sourceMap);
  const smBase64 = (Buffer.from(sm, 'utf8') || '').toString('base64');
  return `/*# sourceMappingURL=data:application/json;charset=utf-8;base64,${smBase64} */`;
}
