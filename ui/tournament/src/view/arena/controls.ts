import type { MaybeVNode } from 'common/snabbdom';
import { h } from 'snabbdom';
import type TournamentController from '../../ctrl';
import type { PageData } from '../../interfaces';
import * as pagination from '../../pagination';

export function arenaControls(ctrl: TournamentController, pag: PageData): MaybeVNode {
  if (pag.nbPages <= 1) return;
  return h('div.tour__controls', [h('div.pager', pagination.renderPager(ctrl, pag))]);
}
