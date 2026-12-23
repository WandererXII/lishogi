import type { MaybeVNodes } from 'common/snabbdom';
import type LobbyController from '../../ctrl';
import { createSeek } from './correspondence';
import * as filterView from './filter';
import * as list from './list';

export default function (ctrl: LobbyController): MaybeVNodes {
  const isSeeks = ctrl.tab === 'seeks';
  const res = isSeeks
    ? ctrl.filter.filterSeeks(ctrl.data.seeks)
    : ctrl.filter.filter(ctrl.stepHooks);
  return [
    filterView.toggle(ctrl, res.hidden),
    list.render(ctrl, res.visible),
    isSeeks && res.visible.length < 10 ? createSeek(ctrl) : null,
  ];
}
