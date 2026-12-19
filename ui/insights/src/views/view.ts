import spinner from 'common/spinner';
import { i18n, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type InsightCtrl from '../ctrl';
import { type Result, type Tab, tabs } from '../types';
import { filter } from './filter';
import { analysis } from './tabs/analysis';
import { custom } from './tabs/custom';
import { moves } from './tabs/moves';
import { opponents } from './tabs/opponents';
import { outcomes } from './tabs/outcomes';
import { times } from './tabs/times';
import { bindActivate } from './util';

export default function (ctrl: InsightCtrl): VNode {
  return h('div.page-menu', [
    side(ctrl),
    h('div.page-menu__content box user-show', [tabsView(ctrl), content(ctrl, ctrl.activeTab)]),
  ]);
}

function side(ctrl: InsightCtrl): VNode {
  return h('aside.page-menu__menu', filter(ctrl));
}

function tabsView(ctrl: InsightCtrl): VNode {
  return h(
    'div.angles number-menu number-menu--tabs menu-box-pop',
    tabs.map(tab =>
      h(
        `a.nm-item to-${tab}`,
        {
          class: {
            active: ctrl.activeTab === tab,
          },
          attrs: {
            'data-tab': tab,
            tabindex: 0,
            role: 'button',
            'aria-pressed': ctrl.activeTab === tab ? 'true' : 'false',
          },
          hook: bindActivate(() => ctrl.changeTab(tab), ctrl.redraw),
        },
        tabName(tab),
      ),
    ),
  );
}

function tabName(tab: Tab): string {
  switch (tab) {
    case 'outcomes':
      return i18n('insights:outcomes');
    case 'moves':
      return i18n('insights:moves');
    case 'times':
      return i18n('insights:times');
    case 'analysis':
      return i18n('search:analysis');
    case 'opponents':
      return i18n('insights:opponents');
    case 'custom':
      return i18n('custom');
  }
}

function content(ctrl: InsightCtrl, tab: Tab): VNode {
  const data = ctrl.data[tab] as any;
  if (!data)
    return h(
      'div.angle-content.loading',
      ctrl.errors[tab] ? h('p', i18n('insights:notAvailable')) : spinner(),
    );

  const res =
    tab === 'outcomes'
      ? outcomes(ctrl, data)
      : tab === 'opponents'
        ? opponents(data)
        : tab === 'moves'
          ? moves(ctrl, data)
          : tab === 'times'
            ? times(ctrl, data)
            : tab === 'analysis'
              ? analysis(ctrl, data)
              : custom(ctrl, data);
  return h('div.angle-content', [res, footer(data)]);
}

function footer(res: Result): VNode {
  return h('div.footer', i18nPluralSame('nbGames', res.nbOfGames));
}
