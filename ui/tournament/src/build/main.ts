import { Shogiground } from 'shogiground';
import { attributesModule, classModule, eventListenersModule, init } from 'snabbdom';
import { boot } from '../boot';
import type TournamentController from '../ctrl';
import makeCtrl from '../ctrl';
import type { TournamentOpts } from '../interfaces';
import view from '../view/main';

const patch = init([classModule, attributesModule, eventListenersModule]);

function main(opts: TournamentOpts): TournamentController {
  return boot(opts, start);
}

function start(opts: TournamentOpts): TournamentController {
  const element = document.querySelector('main.tour')!;

  opts.classes = element.getAttribute('class')!;
  opts.side = element.querySelector('.tour__side')!.cloneNode(true) as HTMLElement;
  opts.faq = element.querySelector('.tour__faq')!.cloneNode(true) as HTMLElement;
  opts.desc = element.querySelector('.tour__desc')?.cloneNode(true) as HTMLElement | undefined;
  opts.playerManagementButton =
    opts.side.querySelector<HTMLElement>('.manage-players') ?? undefined;
  opts.teamEditButton = opts.side.querySelector<HTMLElement>('.tour-team-edit') ?? undefined;

  const ctrl = new makeCtrl(opts, redraw);

  const blueprint = view(ctrl);
  element.innerHTML = '';
  let vnode = patch(element, blueprint);

  function redraw() {
    vnode = patch(vnode, view(ctrl));
  }

  return ctrl;
}

window.lishogi.registerModule(__bundlename__, main);

window.Shogiground = Shogiground;
