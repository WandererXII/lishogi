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

  const redraw: Redraw = () => {
    vnode = patch(vnode || element, ctrl ? loaded(ctrl) : loading());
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
