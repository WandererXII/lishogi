import menuSlowdown from 'common/menu-slowdown';
import { Shogiground } from 'shogiground';
import { attributesModule, classModule, eventListenersModule, init, propsModule } from 'snabbdom';
import EditorCtrl from '../ctrl';
import type { EditorData } from '../interfaces';
import view from '../view/view';

const patch = init([classModule, attributesModule, propsModule, eventListenersModule]);

function main(data: EditorData): EditorCtrl {
  const element = data.element || document.querySelector<HTMLElement>('.board-editor-wrap')!;

  const ctrl = new EditorCtrl(data, redraw);

  element.innerHTML = '';
  let vnode = patch(element, view(ctrl));
  function redraw() {
    vnode = patch(vnode, view(ctrl));
  }

  if (!data.embed) menuSlowdown();

  return ctrl;
}

window.lishogi.registerModule(__bundlename__, main);

window.Shogiground = Shogiground;
