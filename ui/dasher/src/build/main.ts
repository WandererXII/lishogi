import { attributesModule, classModule, init, type VNode } from 'snabbdom';
import { type DasherCtrl, makeCtrl } from '../dasher';
import { loaded, loading } from '../view';

const patch = init([classModule, attributesModule]);
let instance: Promise<DasherCtrl> | undefined;

function main(): Promise<DasherCtrl> {
  if (instance) return instance;
  const element = document.getElementById('dasher_app')!;
  element.replaceChildren();

  let vnode: VNode;
  let ctrl: DasherCtrl;

  let mode: string | undefined;
  const redraw: Redraw = () => {
    const focused = document.activeElement;
    const inside = element.contains(focused);
    vnode = patch(vnode || element, ctrl ? loaded(ctrl) : loading());
    if (inside && !focused?.isConnected) {
      const selector = ctrl.mode() === 'links' ? `[data-mode="${mode}"]` : '.head';
      element.querySelector<HTMLElement>(selector)?.focus();
    }
    mode = ctrl?.mode();
  };

  redraw();

  instance = window.lishogi.xhr.json('GET', '/dasher').then(data => {
    ctrl = makeCtrl(data, redraw);
    redraw();
    return ctrl;
  });
  instance.catch(() => {
    instance = undefined;
  });
  return instance;
}

window.lishogi.registerModule(__bundlename__, main);
