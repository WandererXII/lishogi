import { assetUrl, loadScript } from 'common/assets';
import type { Cache } from './cache';
import type { NnueModule } from './nets';
import { Protocol } from './protocol';
import type { Config, Work } from './types';

type WasmEngineModule = (opts: {
  wasmBinary?: ArrayBuffer;
  locateFile(path: string): string;
  wasmMemory: WebAssembly.Memory;
}) => Promise<Engine>;

interface Engine {
  addMessageListener(cb: (msg: string) => void): void;
  postMessage(msg: string): void;
  FS: {
    mkdir(path: string): void;
    writeFile(path: string, data: Uint8Array): void;
  };
}

interface EvalFile {
  /** Asset path (same scheme as the wasm file), e.g. `vendors/yaneuraou.k-p/eval/nn.bin`. */
  url: string;
  /** Destination path in the engine's virtual filesystem, e.g. `/eval/nn.bin`. */
  fsPath: string;
}

declare global {
  interface Window {
    YaneuraOu_K_P?: WasmEngineModule;
    YaneuraOu_K_P_Micro?: WasmEngineModule;
    Nagisa?: WasmEngineModule;
    P2Shogi?: WasmEngineModule;
    Fairy?: WasmEngineModule;
  }
}

export abstract class AbstractWorker<T> {
  private booted = false;

  constructor(readonly opts: T) {}

  start(work: Work): void {
    if (!this.booted) {
      this.booted = true;
      try {
        const booted = this.boot({ threads: work.threads, hashSize: work.hashSize });
        if (booted instanceof Promise) booted.catch(e => this.onBootError(e));
      } catch (e) {
        this.onBootError(e);
      }
    }
    this.getProtocol().compute(work);
  }

  protected onBootError(err: unknown): void {
    this.booted = false;
    console.error('ceval: engine failed to boot', err);
  }

  stop(): void {
    this.getProtocol().compute(undefined);
  }

  isComputing(): boolean {
    return this.getProtocol().isComputing();
  }

  protected abstract getProtocol(): Protocol;
  protected abstract boot(cfg: Config): void | Promise<void>;
  abstract destroy(): void;
}

interface ThreadedWasmWorkerOpts {
  /** Called when the engine cannot be loaded or aborts at runtime, e.g. out of memory. */
  onError?: (err: unknown) => void;
  baseName: string;
  baseUrl: string;
  module: NnueModule | 'Stockfish';
  version: string;
  /** Created only when the module is instantiated, after the eval files are downloaded. */
  wasmMemory(): WebAssembly.Memory;
  downloadProgress?: (mb: number) => void;
  cache?: Cache;
  /** Eval files to place in the engine's virtual filesystem before boot. */
  evalFiles?: EvalFile[];
}

export class ThreadedWasmWorker extends AbstractWorker<ThreadedWasmWorkerOpts> {
  private static owners = new Map<ThreadedWasmWorkerOpts['module'], ThreadedWasmWorker | false>();
  private static protocols = {
    YaneuraOu_K_P: new Protocol(),
    YaneuraOu_K_P_Micro: new Protocol(),
    Nagisa: new Protocol(),
    P2Shogi: new Protocol(),
    Stockfish: new Protocol(),
  };
  private static engine: {
    YaneuraOu_K_P?: Engine;
    YaneuraOu_K_P_Micro?: Engine;
    Nagisa?: Engine;
    P2Shogi?: Engine;
    Stockfish?: Engine;
  } = {};

  start(work: Work): void {
    if (ThreadedWasmWorker.owners.get(this.opts.module) === false) {
      this.opts.onError?.(new Error('engine unavailable until reload'));
      return;
    }
    ThreadedWasmWorker.owners.set(this.opts.module, this);
    super.start(work);
  }

  protected getProtocol(): Protocol {
    return ThreadedWasmWorker.protocols[this.opts.module];
  }

  /**
   * Fetch an asset as ArrayBuffer, going through the IndexedDB cache when available.
   * Used for both the wasm binary and the external eval files.
   */
  private async fetchBinary(url: string, version: string): Promise<ArrayBuffer> {
    const cache = this.opts.cache;
    if (cache) {
      try {
        const [found, cached] = await cache.get(url, version);
        if (found) return cached;
      } catch (e) {
        console.debug('ceval: idb cache load failed:', e);
      }
    }

    const data: ArrayBuffer = await new Promise((resolve, reject) => {
      const req = new XMLHttpRequest();
      req.open('GET', assetUrl(url, { version }), true);
      req.responseType = 'arraybuffer';
      req.onerror = event => reject(event);
      req.onprogress = event => this.opts.downloadProgress?.(event.loaded);
      req.onload = _ => {
        this.opts.downloadProgress?.(0);
        if (req.status < 200 || req.status >= 300 || !req.response?.byteLength)
          reject(new Error(`ceval: failed to fetch ${url} (HTTP ${req.status})`));
        else resolve(req.response);
      };
      req.send();
    });

    if (cache) {
      try {
        await cache.set(url, version, data);
      } catch (e) {
        console.warn(`ceval: could not cache ${url}, it will be downloaded again next time:`, e);
      }
    }
    return data;
  }

  protected async boot(cfg: Config): Promise<void> {
    if (ThreadedWasmWorker.engine[this.opts.module]) return;

    const version = this.opts.version;

    // Fetch the wasm ourselves only when it can be cached; otherwise let the Emscripten
    // loader fetch it same-origin, as it did before the nets became external files.
    const wasmBinary = this.opts.cache
      ? await this.fetchBinary(`${this.opts.baseUrl + this.opts.baseName}.wasm`, version)
      : undefined;

    // Load Emscripten module.
    await loadScript(
      assetUrl(`${this.opts.baseUrl + this.opts.baseName}.js`, { version, sameDomain: true }),
    );
    // Fetch the eval files before instantiating the module: its shared wasm memory is
    // most of a gigabyte for the larger nets and does not have to be held while the
    // net is still downloading.
    const evalFiles: { fsPath: string; data: ArrayBuffer }[] = [];
    for (const { url, fsPath } of this.opts.evalFiles || []) {
      evalFiles.push({ fsPath, data: await this.fetchBinary(url, version) });
    }

    const engine = await (window as any)[this.opts.module]!({
      wasmBinary,
      locateFile: (path: string) =>
        assetUrl(this.opts.baseUrl + path, {
          version: version,
          sameDomain: true,
        }),
      wasmMemory: this.opts.wasmMemory(),
      onAbort: (reason: string) => this.onBootError(new Error(`engine aborted: ${reason}`)),
    });

    // Place eval files in the virtual filesystem. The engine reads them from
    // EvalDir while handling `isready`, so they must be present before the
    // first command is sent.
    for (const { fsPath, data } of evalFiles) {
      const dir = fsPath.slice(0, fsPath.lastIndexOf('/'));
      if (dir) {
        try {
          engine.FS.mkdir(dir);
        } catch {
          // directory already exists
        }
      }
      engine.FS.writeFile(fsPath, new Uint8Array(data));
    }

    const protocol = this.getProtocol();
    protocol.config = cfg;
    engine.addMessageListener(protocol.received.bind(protocol));
    protocol.connected(msg => {
      if (ThreadedWasmWorker.owners.get(this.opts.module) === false) return;
      console.info(`Engine <- ${msg}`);
      engine.postMessage(msg);
    });
    ThreadedWasmWorker.engine[this.opts.module] = engine;
  }

  protected onBootError(err: unknown): void {
    super.onBootError(err);
    const owner = ThreadedWasmWorker.owners.get(this.opts.module);
    ThreadedWasmWorker.owners.set(this.opts.module, false);
    if (owner) owner.opts.onError?.(err);
  }

  destroy(): void {
    // Terminated instances to not get freed reliably
    // (https://github.com/lichess-org/lila/issues/7334). So instead of
    // destroying, just stop instances and keep them around for reuse.
    if (ThreadedWasmWorker.owners.get(this.opts.module) !== this) return;
    ThreadedWasmWorker.owners.delete(this.opts.module);
    this.getProtocol().compute(undefined);
  }
}
