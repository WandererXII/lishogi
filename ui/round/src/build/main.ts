import menuSlowdown from 'common/menu-slowdown';
import { Shogiground } from 'shogiground';
import { attributesModule, classModule, init } from 'snabbdom';
import { boot } from '../boot';
import RoundController from '../ctrl';
import type { RoundOpts } from '../interfaces';
import { main as view } from '../view/main';
import { renderPostGame } from '../view/post-game';

const patch = init([classModule, attributesModule]);

function main(opts: RoundOpts): RoundController {
  return boot(opts, start);
}

function start(element: HTMLElement, opts: RoundOpts): RoundController {
  const ctrl = new RoundController(opts, redraw);

  const postGame = document.createElement('div');
  element.after(postGame);

  element.innerHTML = '';
  let vnode = patch(element, view(ctrl));
  let postGameVnode = patch(postGame, renderPostGame(ctrl));
  function redraw() {
    vnode = patch(vnode, view(ctrl));
    postGameVnode = patch(postGameVnode, renderPostGame(ctrl));
  }

  window.addEventListener('resize', redraw); // col1 / col2+ transition
  window.addEventListener('load', () => ctrl.autoScroll());

  if (ctrl.isPlaying()) menuSlowdown();

  return ctrl;
}

window.lishogi.registerModule(__bundlename__, main);

window.Shogiground = Shogiground;
