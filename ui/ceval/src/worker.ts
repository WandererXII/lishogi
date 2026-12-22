import { assetUrl, loadScript } from 'common/assets';
import type { Cache } from './cache';
import type { NnueModule } from './nets';
import { Protocol } from './protocol';
import type { Config, Work } from './types';

type WasmEngineModule = (opts: {
  wasmBinary?: ArrayBuffer;
  locateFile(path: string): string;
  wasmMemory: WebAssembly.Memory;
  onAbort?: (reason: unknown) => void;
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
    Stockfish?: WasmEngineModule;
  }
}

export abstract class AbstractWorker<T> {
  private booted = false;

  constructor(readonly opts: T) {}

  start(work: Work): void {
    if (!this.booted) {
      this.booted = true;
      this.boot({ threads: work.threads, hashSize: work.hashSize }).catch(e => {
        console.error('ceval: engine boot failed', e);
        this.booted = false;
        this.onBootFailure(e);
      });
    }
    this.getProtocol().compute(work);
  }

  stop(): void {
    this.getProtocol().compute(undefined);
  }

  isComputing(): boolean {
    return this.getProtocol().isComputing();
  }

  protected abstract getProtocol(): Protocol;
  protected abstract boot(cfg: Config): Promise<void>;
  protected abstract onBootFailure(e: unknown): void;
  abstract destroy(): void;
}

interface ThreadedWasmWorkerOpts {
  baseName: string;
  baseUrl: string;
  module: NnueModule | 'Stockfish';
  version: string;
  /** Called after the downloads, the larger nets need most of a gigabyte. */
  wasmMemory: () => WebAssembly.Memory;
  downloadProgress?: (mb: number) => void;
  onBootFailure?: (e: unknown) => void;
  cache?: Cache;
  /** Eval files to place in the engine's virtual filesystem before boot. */
  evalFiles?: EvalFile[];
}

export class ThreadedWasmWorker extends AbstractWorker<ThreadedWasmWorkerOpts> {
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
  private static booting: Partial<Record<ThreadedWasmWorkerOpts['module'], Promise<void>>> = {};
  // An aborted engine stays unusable until the page is reloaded.
  private static aborted = new Set<ThreadedWasmWorkerOpts['module']>();
  private static active: Partial<Record<ThreadedWasmWorkerOpts['module'], ThreadedWasmWorker>> = {};

  start(work: Work): void {
    if (ThreadedWasmWorker.aborted.has(this.opts.module)) {
      this.onBootFailure(new Error('engine aborted, reload the page'));
      return;
    }
    ThreadedWasmWorker.active[this.opts.module] = this;
    super.start(work);
  }

  isComputing(): boolean {
    return !ThreadedWasmWorker.aborted.has(this.opts.module) && super.isComputing();
  }

  protected getProtocol(): Protocol {
    return ThreadedWasmWorker.protocols[this.opts.module];
  }

  protected onBootFailure(e: unknown): void {
    this.opts.onBootFailure?.(e);
  }

  private onAbort(reason: unknown): void {
    const module = this.opts.module;
    console.error('ceval: engine aborted', reason);
    ThreadedWasmWorker.aborted.add(module);
    // The engine is shared, so the worker using it may not be the one that booted it.
    ThreadedWasmWorker.active[module]?.onBootFailure(reason);
  }

  /**
   * Fetch an asset as ArrayBuffer, going through the IndexedDB cache when available.
   * Used for both the wasm binary and the external eval files.
   */
  private async fetchBinary(
    url: string,
    version: string,
    onProgress: (loaded: number) => void,
  ): Promise<ArrayBuffer> {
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
      req.open('GET', assetUrl(url), true);
      req.responseType = 'arraybuffer';
      req.onerror = event => reject(event);
      req.onprogress = event => onProgress(event.loaded);
      req.onload = _ => {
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

  protected boot(cfg: Config): Promise<void> {
    // Instances share one engine per module. Dedupe in-flight boots too, so a second
    // worker created while the first is still downloading doesn't instantiate again.
    const module = this.opts.module;
    if (ThreadedWasmWorker.engine[module]) return Promise.resolve();
    ThreadedWasmWorker.booting[module] ??= this.doBoot(cfg).catch(e => {
      ThreadedWasmWorker.booting[module] = undefined;
      throw e;
    });
    return ThreadedWasmWorker.booting[module];
  }

  private async doBoot(cfg: Config): Promise<void> {
    const version = this.opts.version;
    const evalFiles = this.opts.evalFiles || [];

    // Report one running total over all files rather than restarting per file.
    const loaded = new Map<string, number>();
    let finished = false;
    const progress = (url: string) => (bytes: number) => {
      if (finished) return;
      loaded.set(url, bytes);
      let total = 0;
      for (const n of loaded.values()) total += n;
      this.opts.downloadProgress?.(total);
    };

    let engine: Engine;
    let evalData: ArrayBuffer[];
    try {
      // The eval files don't depend on the engine, so download them alongside it.
      const evalDownloads = Promise.all(
        evalFiles.map(f => this.fetchBinary(f.url, version, progress(f.url))),
      );
      // Keep a failure here from surfacing as unhandled if the wasm fails first.
      evalDownloads.catch(() => {});

      // Fetch the wasm ourselves only when it can be cached; otherwise let the Emscripten
      // loader fetch it same-origin, as it did before the nets became external files.
      const wasmPath = `${this.opts.baseUrl + this.opts.baseName}.wasm`;
      const wasmBinary = this.opts.cache
        ? await this.fetchBinary(wasmPath, version, progress(wasmPath))
        : undefined;

      // Load Emscripten module.
      await loadScript(
        assetUrl(`${this.opts.baseUrl + this.opts.baseName}.js`, { sameDomain: true }),
      );
      evalData = await evalDownloads;

      engine = await window[this.opts.module]!({
        wasmBinary,
        locateFile: (path: string) => assetUrl(this.opts.baseUrl + path, { sameDomain: true }),
        wasmMemory: this.opts.wasmMemory(),
        onAbort: reason => this.onAbort(reason),
      });
    } finally {
      finished = true;
      this.opts.downloadProgress?.(0);
    }

    // Place eval files in the virtual filesystem. The engine reads them from
    // EvalDir while handling `isready`, so they must be present before the
    // first command is sent.
    evalFiles.forEach(({ fsPath }, i) => {
      const dir = fsPath.slice(0, fsPath.lastIndexOf('/'));
      if (dir) {
        try {
          engine.FS.mkdir(dir);
        } catch {
          // directory already exists
        }
      }
      engine.FS.writeFile(fsPath, new Uint8Array(evalData[i]));
    });

    const protocol = this.getProtocol();
    protocol.config = cfg;
    engine.addMessageListener(protocol.received.bind(protocol));
    protocol.connected(msg => {
      if (ThreadedWasmWorker.aborted.has(this.opts.module)) return;
      console.info(`Engine <- ${msg}`);
      engine.postMessage(msg);
    });
    ThreadedWasmWorker.engine[this.opts.module] = engine;
  }

  destroy(): void {
    // Terminated instances to not get freed reliably
    // (https://github.com/lichess-org/lila/issues/7334). So instead of
    // destroying, just stop instances and keep them around for reuse.
    this.getProtocol().compute(undefined);
  }
}
