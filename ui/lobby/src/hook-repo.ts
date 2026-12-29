import type LobbyController from './ctrl';
import type { Hook, Tab } from './interfaces';
import { withinRatingRange } from './util';

export const tabs: Tab[] = ['real_time', 'presets'];

// from this tab or another one
function isOwn(ctrl: LobbyController, hook: Hook): boolean {
  if (hook.sri === window.lishogi.sri) return true;
  return hook.u
    ? hook.u.toLowerCase() === ctrl.data.me?.username.toLowerCase()
    : ctrl.browserTabs.isAnonHook(hook.id);
}

function init(ctrl: LobbyController, hook: Hook): void {
  if (!hook.variant) hook.variant = 'standard';

  if (isOwn(ctrl, hook)) hook.action = 'cancel';
  else {
    const isAuth = !!hook.u;
    const perfRating = ctrl.ratings?.[hook.perf];
    if ((!isAuth || !ctrl.isAnon) && (!perfRating || withinRatingRange(hook, perfRating.rating)))
      hook.action = 'join';
    else hook.action = 'unjoinable';
  }
}

export function add(ctrl: LobbyController, hook: Hook): boolean {
  init(ctrl, hook);

  const flushable =
    hook.action === 'cancel' ||
    (ctrl.data.hooks.length === ctrl.stepHooks.length &&
      ctrl.data.hooks.every(h => ctrl.stepHooks.some(s => s.id === h.id)));
  ctrl.data.hooks.push(hook);
  return flushable;
}

export function setAll(ctrl: LobbyController, hooks: Hook[]): void {
  hooks.forEach(h => {
    init(ctrl, h);
  });
  ctrl.data.hooks = hooks;
}

export function refreshActions(ctrl: LobbyController): void {
  ctrl.data.hooks.forEach(h => {
    init(ctrl, h);
  });
}

export function remove(ctrl: LobbyController, id: string): void {
  ctrl.data.hooks = ctrl.data.hooks.filter(h => h.id !== id);
  ctrl.stepHooks.forEach(h => {
    if (h.id === id) h.disabled = true;
  });
  if (ctrl.currentPresetId && !ctrl.data.hooks.some(h => h.sri === window.lishogi.sri))
    ctrl.currentPresetId = undefined;
}

export function syncIds(ctrl: LobbyController, ids: string[]): void {
  ctrl.data.hooks = ctrl.data.hooks.filter(h => ids.includes(h.id));
  if (ctrl.currentPresetId && !ctrl.data.hooks.some(h => h.sri === window.lishogi.sri))
    ctrl.currentPresetId = undefined;
}

export function find(ctrl: LobbyController, id: string): Hook | undefined {
  return ctrl.data.hooks.find(h => h.id === id);
}
