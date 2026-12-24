import {
  type FSWatcher,
  watch as fswatch,
  readdirSync,
  statSync,
  type WatchEventType,
} from 'node:fs';
import path from 'node:path';

// Only files are reported: 'rename' when one appears or disappears, 'change' otherwise.
export type Changes = ReadonlyMap<string, WatchEventType>;

export interface Watcher {
  close: () => void;
}

// On Linux a recursive fs.watch follows inodes, so it goes silent for any file
// replaced by an atomic save (write temp + rename over). Watch each directory instead.
const nativeRecursive = process.platform !== 'linux';

const slowBuildMs = 30_000;

export function watchers(
  paths: string[],
  f: (changes: Changes) => Promise<void>,
  delay = 100,
): Watcher {
  let pending = new Set<string>();
  let timeoutId: ReturnType<typeof setTimeout> | undefined;
  let running = false;

  const known = new Set<string>();
  const treeWatchers = new Map<string, FSWatcher>();
  const parentWatchers: FSWatcher[] = [];

  const record = (filepath: string) => {
    pending.add(filepath);
    schedule();
  };

  const schedule = () => {
    clearTimeout(timeoutId);
    timeoutId = setTimeout(flush, delay);
  };

  const takeBatch = (): Changes => {
    const batch = new Map<string, WatchEventType>();
    for (const p of pending) {
      const existed = known.has(p);
      const exists = isFile(p);
      if (existed || exists) batch.set(p, existed && exists ? 'change' : 'rename');
      if (exists) known.add(p);
      else known.delete(p);
    }
    pending = new Set();
    return batch;
  };

  const flush = async () => {
    if (running || pending.size === 0) return;
    const batch = takeBatch();
    if (batch.size === 0) return;
    running = true;
    const slowWarning = setTimeout(() => {
      console.warn(
        `Build still running after ${slowBuildMs / 1000}s, new changes wait for it: ${[...batch.keys()].join(', ')}`,
      );
    }, slowBuildMs);
    try {
      await f(batch);
    } catch (error) {
      console.error(error);
    } finally {
      clearTimeout(slowWarning);
      running = false;
      if (pending.size) schedule();
    }
  };

  const watchDir = (
    dir: string,
    recursive: boolean,
    onEvent: (event: WatchEventType, filename: string | null) => void,
  ): FSWatcher => {
    const watcher = fswatch(dir, { recursive }, onEvent);
    watcher.on('error', error => console.error(`Watching ${dir} failed:`, error));
    return watcher;
  };

  const addTree = (dir: string, isRoot: boolean, onFile: (filepath: string) => void) => {
    try {
      if (isRoot || !nativeRecursive) {
        treeWatchers.set(
          dir,
          watchDir(dir, nativeRecursive, (event, filename) => {
            if (!filename) refreshTree(dir, isRoot);
            else if (event === 'rename') refreshTree(path.join(dir, filename), false);
            else record(path.join(dir, filename));
          }),
        );
      }
      for (const entry of readdirSync(dir, { withFileTypes: true })) {
        const entryPath = path.join(dir, entry.name);
        if (entry.isDirectory()) addTree(entryPath, false, onFile);
        else onFile(entryPath);
      }
    } catch (error: any) {
      if (error.code !== 'ENOENT') throw error;
    }
  };

  const refreshTree = (target: string, isRoot: boolean) => {
    record(target);
    if (!known.has(target)) {
      const inTarget = (p: string) => p === target || p.startsWith(target + path.sep);
      for (const [dir, watcher] of treeWatchers) {
        if (!inTarget(dir)) continue;
        watcher.close();
        treeWatchers.delete(dir);
      }
      for (const p of known) if (inTarget(p)) record(p);
    }
    if (isDirectory(target)) addTree(target, isRoot, record);
  };

  // Watch targets through their parent folder, so replacing one doesn't detach the watcher.
  const targets = new Map<string, Map<string, { isDir: boolean }>>();
  for (const p of new Set(paths)) {
    const isDir = isDirectory(p);
    if (!isDir && !isFile(p)) continue;
    const parent = path.dirname(p);
    if (!targets.has(parent)) targets.set(parent, new Map());
    targets.get(parent)!.set(path.basename(p), { isDir });
    if (isDir) addTree(p, true, file => known.add(file));
    else known.add(p);
  }

  for (const [parent, names] of targets) {
    const refresh = (name: string) => {
      const target = path.join(parent, name);
      if (names.get(name)!.isDir) refreshTree(target, true);
      else record(target);
    };
    parentWatchers.push(
      watchDir(parent, false, (event, filename) => {
        if (filename && names.has(filename)) {
          if (event === 'rename' || !names.get(filename)!.isDir) refresh(filename);
        } else if (!filename || filename === path.basename(parent)) {
          // the parent itself was moved or deleted
          for (const name of names.keys()) refresh(name);
        }
      }),
    );
  }

  return {
    close: () => {
      clearTimeout(timeoutId);
      for (const watcher of [...parentWatchers, ...treeWatchers.values()]) watcher.close();
    },
  };
}

function isFile(p: string): boolean {
  return statSync(p, { throwIfNoEntry: false })?.isFile() ?? false;
}

function isDirectory(p: string): boolean {
  return statSync(p, { throwIfNoEntry: false })?.isDirectory() ?? false;
}
