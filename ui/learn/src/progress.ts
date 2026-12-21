import { i18n } from 'i18n';
import { stages } from './categories';
import type { LearnOpts, LearnProgress, Score } from './interfaces';

const key = 'learn.progress';

type Stages = LearnProgress['stages'];
type Change = { stageKey: string; levelId: number; score: Score } | 'reset';

export class ProgressStorage {
  progress: LearnProgress;
  private confirmed: Stages;
  private pending: Change[] = [];

  constructor(
    opts: LearnOpts,
    private redraw: () => void,
  ) {
    this.progress = opts.data
      ? { ...opts.data, stages: readStages(opts.data.stages) }
      : readStored();
    this.confirmed = this.progress.stages;
  }

  // only scores of current levels count
  has(stageKey: string): boolean {
    return this.get(stageKey).some(s => s > 0);
  }

  // stored scores can be longer than the stage (levels were removed since)
  get(stageKey: string): number[] {
    const scores = this.progress.stages[stageKey]?.scores || [];
    return scores.slice(0, stages.find(s => s.key === stageKey)?.levels.length);
  }

  reset(): void {
    if (this.progress._id) this.enqueue('reset');
    else {
      window.lishogi.storage.remove(key);
      this.pending = [];
      this.progress.stages = {};
    }
  }

  saveScore(stageKey: string, levelId: number, score: Score): void {
    const change = { stageKey, levelId, score };
    if (this.progress._id) {
      if (this.progress.stages[stageKey]?.scores[levelId - 1] >= score) return;
      this.enqueue(change);
      return;
    }

    // Only replay unsaved scores over other tabs' changes, including resets.
    const stored = readStored().stages;
    const merged = this.pending.reduce(applyChange, stored);
    this.progress.stages = applyChange(merged, change);
    if (this.progress.stages !== merged) this.pending.push(change);
    if (!this.pending.length) return;
    try {
      window.lishogi.storage.set(key, JSON.stringify(this.progress));
      this.pending = [];
    } catch (_) {
      failed(i18n('learn:failedToSaveScore'));
    }
  }

  private enqueue(change: Change): void {
    this.progress.stages = applyChange(this.progress.stages, change);
    if (this.pending.push(change) === 1) void this.flush();
  }

  // Settle account changes in order, then replay only the still-pending changes.
  private async flush(): Promise<void> {
    while (this.pending.length) {
      const change = this.pending[0];
      try {
        if (change === 'reset') {
          await xhrReset();
          this.confirmed = {};
        } else {
          const { stageKey, levelId, score } = change;
          const res = await xhrSaveScore(stageKey, levelId, score);
          this.confirmed = applyChange(this.confirmed, change);
          res?.stage?.scores?.forEach((s: number, i: number) => {
            this.confirmed = applyChange(this.confirmed, {
              stageKey,
              levelId: i + 1,
              score: toScore(s),
            });
          });
        }
      } catch (_) {
        failed(
          change === 'reset'
            ? i18n('learn:failedToResetProgress')
            : i18n('learn:failedToSaveScore'),
        );
      }
      this.pending.shift();
      this.progress.stages = this.pending.reduce(applyChange, this.confirmed);
      this.redraw();
    }
  }
}

function applyChange(stages: Stages, change: Change): Stages {
  if (change === 'reset') return {};
  const { stageKey, levelId, score } = change;
  const scores = stages[stageKey]?.scores || [];
  if (scores[levelId - 1] >= score) return stages;
  const next = scores.slice();
  next[levelId - 1] = score;
  return { ...stages, [stageKey]: { scores: next } };
}

function readStored(): LearnProgress {
  try {
    return { stages: readStages(JSON.parse(window.lishogi.storage.get(key) || 'null')?.stages) };
  } catch (_) {
    return { stages: {} };
  }
}

// drops damaged entries
function readStages(raw: unknown): LearnProgress['stages'] {
  const stages: LearnProgress['stages'] = {};
  if (raw && typeof raw === 'object')
    for (const [k, v] of Object.entries(raw))
      if (Array.isArray(v?.scores)) stages[k] = { scores: Array.from(v.scores, toScore) };
  return stages;
}

function toScore(s: unknown): Score {
  if (typeof s !== 'number' || !(s > 0)) return 0;
  return Math.min(Math.floor(s), 3) as Score;
}

function failed(msg: string): void {
  window.lishogi.announce({ msg });
}

function xhrReset(): Promise<any> {
  return window.lishogi.xhr.json('POST', '/learn/reset');
}

function xhrSaveScore(stageKey: string, levelId: number, score: number): Promise<any> {
  return window.lishogi.xhr.json('POST', '/learn/score', {
    formData: {
      stage: stageKey,
      level: levelId,
      score: score,
    },
  });
}
