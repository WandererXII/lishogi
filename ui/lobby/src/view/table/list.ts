import { getPerfIcon } from 'common/perf-icons';
import { i18n } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { rankFromRating, rankName, rankTag } from 'shogi/rank';
import { usernameVNodes } from 'shogi/username';
import { h, type VNode } from 'snabbdom';
import type LobbyController from '../../ctrl';
import type { Hook, Seek, SortKey } from '../../interfaces';
import { sortOffers } from '../../sort';
import { handicapName, isAnonOffer, isHook, isRated, timeText, usernameOf } from '../../util';
import { bindActivate, tds } from '../util';

const hidesRanks = (): boolean => document.body.classList.contains('no-ranks');

function renderRank(hs: Hook | Seek): VNode | string {
  if (!hs.rating || isAnonOffer(hs)) return '-';
  const provisional = isHook(hs) ? hs.prov : hs.provisional;
  const rank = rankFromRating(hs.rating);
  if (provisional) return h('span.unknown', `${hidesRanks() ? hs.rating : rankName(rank)}?`);
  return hidesRanks() ? `${hs.rating}` : rankTag(rank);
}

function renderHookOrSeek(hs: Hook | Seek, isAnon: boolean) {
  const disabled = isHook(hs) && !!hs.disabled;
  const username = usernameOf(hs);
  const active = !disabled && hs.action !== 'unjoinable';
  const title = disabled
    ? ''
    : hs.action === 'join'
      ? `${i18n('joinTheGame')} | ${i18nPerf(hs.perf)}`
      : hs.action === 'unjoinable'
        ? isAnon
          ? i18n('registeredJoinTheGame')
          : i18n('outsideYourRating')
        : i18n('cancel');
  return h(
    `tr.hook.${hs.action}`,
    {
      key: hs.id,
      class: { disabled },
      attrs: {
        title,
        'data-id': hs.id,
        role: 'button',
        tabindex: active ? 0 : -1,
        'aria-disabled': !active,
      },
    },
    tds([
      h(`span.is.is2.color-icon.${(isHook(hs) ? hs.c : hs.color) || 'random'}`),
      renderRank(hs),
      username && !isAnonOffer(hs)
        ? h(
            'span.ulink.ulpt',
            {
              attrs: { 'data-href': `/@/${username}` },
              class: {
                long: username.length > 15,
                'very-long': username.length > 18,
              },
            },
            usernameVNodes({
              username,
              countryCode: hs.cc,
            }),
          )
        : h('span.anon', i18n('anonymousUser')),
      timeText(hs),
      h(
        'span',
        {
          attrs: { 'data-icon': getPerfIcon(hs.perf) },
        },
        handicapName(hs) || (isRated(hs) ? i18n('rated') : i18n('casual')),
      ),
    ]),
  );
}

function isStandard(value: boolean) {
  return (hs: Hook | Seek) => (hs.variant === 'standard') === value;
}

function isMine(hs: Hook | Seek) {
  return hs.action === 'cancel';
}

function isJoinable(hs: Hook | Seek) {
  return hs.action === 'join';
}

function isNotJoinable(hs: Hook | Seek) {
  return !isJoinable(hs);
}

function isNotMine(hs: Hook | Seek) {
  return !isMine(hs);
}

function sortableTh(ctrl: LobbyController, key: SortKey, label: string): VNode {
  return h(
    'th',
    {
      class: {
        sortable: true,
        sort: ctrl.sort.startsWith(key),
        reverse: ctrl.sort === `${key}-reverse`,
      },
      attrs: { tabindex: 0, role: 'button' },
      hook: bindActivate('click', () => ctrl.setSort(key), ctrl.redraw),
    },
    [h('i.is'), label],
  );
}

export function render(ctrl: LobbyController, allHS: Seek[] | Hook[]): VNode {
  const mine = allHS.filter(isMine);
  const notMine = allHS.filter(isNotMine);

  const standards = notMine.filter(isStandard(true));
  const standardsJoinable = standards.filter(isJoinable);
  const standardsNotJoinable = standards.filter(isNotJoinable);

  const variants = notMine.filter(isStandard(false));
  const variantsJoinable = variants.filter(isJoinable);
  const variantsNotJoinable = variants.filter(isNotJoinable);

  sortOffers(mine, ctrl.sort);
  sortOffers(standardsJoinable, ctrl.sort);
  sortOffers(standardsNotJoinable, ctrl.sort);
  sortOffers(variantsJoinable, ctrl.sort);
  sortOffers(variantsNotJoinable, ctrl.sort);

  const render = (hs: Hook | Seek) => renderHookOrSeek(hs, ctrl.isAnon);

  const renderedHss = [
    ...standardsJoinable.map(render),
    ...standardsNotJoinable.map(render),
    variants.length
      ? h(
          'tr.variants',
          {
            key: 'variants',
          },
          [
            h(
              'td',
              {
                attrs: { colspan: 5 },
              },
              `— ${i18n('variant')} —`,
            ),
          ],
        )
      : null,
    ...variantsJoinable.map(render),
    ...variantsNotJoinable.map(render),
  ];
  renderedHss.unshift(...mine.map(render));
  return h('table.hooks__list', [
    h(
      'thead',
      h('tr', [
        h('th'), // color icon
        sortableTh(ctrl, 'rating', hidesRanks() ? i18n('rating') : i18n('rankGrade')),
        sortableTh(ctrl, 'player', i18n('player')),
        sortableTh(ctrl, 'time', i18n('time')),
        sortableTh(ctrl, 'mode', i18n('mode')),
      ]),
    ),
    h(
      'tbody',
      {
        class: { stepping: ctrl.tab === 'real_time' && ctrl.stepping },
        hook: bindActivate(
          'click',
          target => {
            const elId = target.closest('tr')?.getAttribute('data-id');
            if (!elId) return;
            if (ctrl.tab === 'seeks') ctrl.clickSeek(elId);
            else ctrl.clickHook(elId);
          },
          ctrl.redraw,
        ),
      },
      renderedHss,
    ),
  ]);
}
