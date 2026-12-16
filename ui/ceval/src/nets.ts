import { useJapanese } from 'common/common';
import { EngineCode, engineNameFromCode } from 'shogi/engine-name';
import type { EngineModel, NnueEngine } from './types';

/**
 * Registry of the NNUE engines shipped with the client.
 *
 * Adding another AI means adding an entry here plus vendored assets under
 * `ui/@build/vendor/assets/<dir>/` (a `lib/` with the wasm and an `eval/` with the nets).
 *
 * Note: the evaluation scale (FV_SCALE) is not configured here. It is baked into each
 * wasm build at compile time via `tools/build/wasm_build.js` (`ENGINE_OPTIONS="FV_SCALE=..."`),
 * so a new net with a different recommended scale needs its own build entry.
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
  module: 'YaneuraOu_K_P' | 'YaneuraOu_K_P_Micro';
  /** Cache-busting version for the wasm binary and the net files. */
  version: string;
}

export const nnueNets: NnueNet[] = [
  {
    value: 'yaneuraou-mini',
    nameJa: 'つようら王11 mini',
    name: 'TsuyouraOu 11 mini',
    dir: 'yaneuraou.k-p',
    module: 'YaneuraOu_K_P',
    version: 'a76b9f2-o3',
  },
  {
    value: 'yaneuraou-micro',
    nameJa: 'つようら王11 micro',
    name: 'TsuyouraOu 11 micro',
    dir: 'yaneuraou.k-p-micro',
    module: 'YaneuraOu_K_P_Micro',
    version: 'a76b9f2-micro-o3',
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
