import { clockShow } from 'common/clock';
import { useJapanese } from 'common/common';
import { icons } from 'common/icons';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { colonSymbol } from 'i18n/util';
import { engineName } from 'shogi/engine-name';
import { type Hooks, h, type VNode, type VNodes } from 'snabbdom';
import type LobbyController from '../ctrl';
import type { Hook, Preset, PresetOpts, Seek } from '../interfaces';
import { bindActivate } from './util';

export function render(ctrl: LobbyController): VNodes {
  return ctrl.allPresets
    .map(p => presetButton(p, ctrl))
    .concat(
      h('div.preset-configs', [
        h('div.slider-wrap', [
          h('div.label', [
            i18n('ratingRange'),
            colonSymbol(),
            h('strong', `${ctrl.presetOpts.ratingDiff()}`),
          ]),
          slider(ctrl, allRatingDiffs),
        ]),
      ]),
    );
}

const minRatingDiff = 100;
const allRatingDiffs: number[] = Array.from(Array(10 - 1), (_, i) => minRatingDiff + i * 50);
function slider(ctrl: LobbyController, options: number[]): VNode {
  return h('input.slider', {
    attrs: {
      id: 'preset-rating-diff',
      type: 'range',
      min: 0,
      max: options.length - 1,
      step: 1,
      disabled: false,
    },
    hook: {
      insert: vnode => {
        const el = vnode.elm as HTMLInputElement;
        const prop = ctrl.presetOpts.ratingDiff;
        const propValue = Number.parseInt(prop());
        const index = options.findIndex(n => n == propValue);
        el.value = index.toString();
        el.addEventListener('input', () => {
          const value = options[Number.parseInt(el.value)];
          prop(value);
          ctrl.redraw();
        });
        el.addEventListener('mouseout', () => el.blur());
      },
    },
  });
}

export function presetHooks(ctrl: LobbyController): Hooks {
  return bindActivate(
    'click',
    target => {
      const el = target.closest<HTMLElement>('[data-id]');
      if (!el || el.classList.contains('disabled')) return;
      const id = el.getAttribute('data-id');
      const preset = ctrl.allPresets.find(p => p.id === id);
      if (preset) ctrl.clickPreset(preset);
    },
    ctrl.redraw,
  );
}

function presetPerf(p: Preset): Perf {
  return p.timeMode == 2 ? 'correspondence' : 'realTime';
}

function presetLabel(p: Preset, perf: Perf): string | undefined {
  if (useJapanese()) {
    if (!p.lim && p.byo) return `1手${p.byo}秒`;
    else if (p.lim && !p.byo) return `${p.lim}分切れ負け`;
    else if (p.lim && p.byo) return `${p.lim}分・秒読み${p.byo}秒`;

    return i18nPerf(perf);
  } else if (perf !== 'realTime') {
    return i18nPerf(perf);
  } else return;
}

function presetButton(p: Preset, ctrl: LobbyController): VNode {
  const clock =
    p.timeMode == 2 ? i18nPluralSame('nbDays', p.days) : clockShow(p.lim * 60, p.byo, p.inc, p.per);
  const perf = presetPerf(p);
  const separator = useJapanese() ? '・' : ' - ';
  const label = p.ai
    ? `AI${separator}${i18nFormat('levelX', p.ai).toLowerCase()}`
    : presetLabel(p, perf);
  const isReady =
    !!p.ai ||
    (p.timeMode == 2
      ? ctrl.data.seeks.some(s => isSameSeek(p, s, ctrl))
      : ctrl.data.hooks.some(h => isSameHook(h, clock, perf, ctrl)));
  const disabled = ctrl.currentPresetId === p.id || (p.timeMode === 2 && !ctrl.data.me);
  const attrs: Record<string, string | number | boolean> = {
    'data-id': p.id,
    role: 'button',
    tabindex: disabled ? -1 : 0,
    'aria-disabled': disabled,
  };
  if (p.ai) attrs.title = engineName('standard', undefined, p.ai);

  return h(
    `div${p.ai === 1 && ctrl.presetOpts.isNewPlayer ? '.highlight' : ''}`,
    {
      attrs,
      class: {
        highlight: p.ai === 1 && ctrl.presetOpts.isNewPlayer,
        disabled,
      },
    },
    [
      h('div.clock', clock),
      h('div.perf', label),
      isReady
        ? h('i.check-mark', {
            attrs: {
              'data-icon': icons.circleFull,
              title: i18n('readyToPlay'),
            },
          })
        : null,
    ],
  );
}

// mirrors the server matching (Hook/Seek.compatibleWith): auth, mode, handicap and mutual ratings
function isSameSeek(p: Preset, s: Seek, ctrl: LobbyController): boolean {
  return (
    s.variant === 'standard' &&
    !s.handicap &&
    s.days === p.days &&
    s.mode === 1 &&
    !!ctrl.data.me &&
    s.username !== ctrl.data.me.username &&
    ratingInRange('correspondence', s.rr, s.rating, ctrl.presetOpts)
  );
}

function isSameHook(h: Hook, clk: string, perf: Perf, ctrl: LobbyController): boolean {
  // presets post rated hooks for signed-in players and casual ones for guests
  const isAuth = !ctrl.isAnon;
  return (
    h.variant === 'standard' &&
    !h.handicap &&
    h.clock === clk &&
    !!h.u === isAuth &&
    (h.ra === 1) === isAuth &&
    h.sri !== window.lishogi.sri &&
    (!isAuth || h.u !== ctrl.data.me?.username) &&
    (!isAuth || ratingInRange(perf, h.rr, h.rating, ctrl.presetOpts))
  );
}

function ratingInRange(
  perf: Perf,
  range: string | undefined,
  theirRating: number | undefined,
  opts: PresetOpts,
): boolean {
  // the preset POST sends a range around the rating even when it is clueless
  const myRating = opts.ratings?.[perf]?.rating;
  if (!myRating) return true;
  const diff = Number.parseInt(opts.ratingDiff());
  const inTheirRange = (() => {
    if (!range) return true;
    const parsed = range.split('-').map(s => Number.parseInt(s));
    if (parsed.length !== 2 || parsed.some(isNaN)) return true;
    return myRating >= parsed[0] && myRating <= parsed[1];
  })();
  return (
    inTheirRange &&
    (!theirRating || (theirRating >= myRating - diff && theirRating <= myRating + diff))
  );
}
