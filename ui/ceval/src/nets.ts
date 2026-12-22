import { useJapanese } from 'common/common';
import { EngineCode, engineNameFromCode } from 'shogi/engine-name';
import type { EngineModel, NnueEngine } from './types';

export type NnueModule = 'YaneuraOu_K_P' | 'YaneuraOu_K_P_Micro' | 'Nagisa' | 'P2Shogi';

/**
 * Registry of the NNUE engines shipped with the client.
 *
 * Adding another AI means adding an entry here plus vendored assets under
 * `ui/@build/vendor/assets/<dir>/` (a `lib/` with the wasm and an `eval/` with the nets).
 *
 * Note: the evaluation scale (FV_SCALE) is not configured here. For the TsuyouraOu builds
 * it is baked in at compile time via `tools/build/wasm_build.js` (`ENGINE_OPTIONS="FV_SCALE=..."`),
 * while NAGISA V4 sets it in the `eval_options.txt` staged next to its net.
 */
export interface NnueNet {
  /** Stored preference value. */
  value: NnueEngine;
  /** Display name for the Japanese UI. */
  nameJa: string;
  /** Display name for every other locale. */
  name: string;
  /** Directory under public/vendors holding lib/ and eval/. */
  dir: string;
  /** Emscripten module export name. */
  module: NnueModule;
  /** Cache-busting version for the wasm binary and the net files. */
  version: string;
  /** File names under eval/ that are staged into the engine's virtual filesystem at /eval/. */
  evalFiles: string[];
  /** Initial shared wasm memory, in 64 KiB pages, that this net needs to load. */
  minMemoryPages: number;
  /** Upper bound on threads for this net; heavy nets allocate a lot of memory per thread. */
  maxThreads?: number;
}

export const nnueNets: NnueNet[] = [
  {
    value: 'yaneuraou-mini',
    nameJa: 'つようら王11 mini',
    name: 'TsuyouraOu 11 mini',
    dir: 'yaneuraou.k-p',
    module: 'YaneuraOu_K_P',
    version: 'a76b9f2-o3',
    evalFiles: ['nn.bin', 'progress.bin'],
    minMemoryPages: 2048,
  },
  {
    value: 'yaneuraou-micro',
    nameJa: 'つようら王11 micro',
    name: 'TsuyouraOu 11 micro',
    dir: 'yaneuraou.k-p-micro',
    module: 'YaneuraOu_K_P_Micro',
    version: 'a76b9f2-micro-o3',
    evalFiles: ['nn.bin', 'progress.bin'],
    minMemoryPages: 2048,
  },
  {
    value: 'nagisa',
    nameJa: 'NAGISA V4',
    name: 'NAGISA V4',
    dir: 'yaneuraou.nagisa',
    module: 'Nagisa',
    version: 'nagisa-v4',
    evalFiles: ['nn.bin', 'progress.bin', 'eval_options.txt'],
    minMemoryPages: 16384,
    maxThreads: 1,
  },
  {
    value: 'p2shogi',
    nameJa: 'p2shogi v9',
    name: 'p2shogi v9',
    dir: 'yaneuraou.p2nnue',
    module: 'P2Shogi',
    version: 'p2shogi-v9',
    evalFiles: ['nn.bin', 'opn.bin', 'kh.bin', 'kh.bin.json', 'progress.bin'],
    minMemoryPages: 20480,
    maxThreads: 1,
  },
];

export const defaultNnueNet: NnueNet = nnueNets[0];

export function getNnueNet(value: string): NnueNet {
  return nnueNets.find(net => net.value === value) ?? defaultNnueNet;
}

export const engineModels: EngineModel[] = [...nnueNets.map(net => net.value), 'fairy'];

export function modelLabel(model: EngineModel): string {
  if (model === 'fairy') return engineNameFromCode(EngineCode.Fairy);
  const net = getNnueNet(model);
  return useJapanese() ? net.nameJa : net.name;
}
