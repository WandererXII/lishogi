import { icons } from 'common/icons';
import { getPerfIcon } from 'common/perf-icons';
import { i18n } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { rankFromRating, rankTagHtml } from 'shogi/rank';
import { h, type VNode } from 'snabbdom';
import type LobbyController from '../../ctrl';
import type { Hook, Seek } from '../../interfaces';
import { handicapText, isHook, timeText } from '../../util';
import { bindActivate } from '../util';

function percents(v: number) {
  return `${v}%`;
}

function clickPlot(ctrl: LobbyController, hs: Hook | Seek): void {
  if (isHook(hs)) ctrl.clickHook(hs.id);
  else ctrl.clickSeek(hs.id);
}

function renderPlot(ctrl: LobbyController, hs: Hook | Seek): VNode {
  const bottom = Math.max(0, yCoord(hs));
  const left = Math.max(0, xCoord(hs));
  const klass = ['plot.new', (isHook(hs) ? hs.ra : hs.mode) ? 'rated' : 'casual', hs.action].join(
    '.',
  );
  return h(`span#${hs.id}.${klass}`, {
    key: hs.id,
    attrs: {
      'data-icon': getPerfIcon(hs.perf),
      style: `bottom:${percents(bottom)};left:${percents(left)}`,
      role: 'button',
      tabindex: hs.action === 'unjoinable' ? -1 : 0,
    },
    hook: {
      insert(vnode) {
        window.lishogi.hookTooltip(vnode.elm as HTMLElement, popup => {
          popup.innerHTML = renderTooltip(hs, ctrl.isAnon);
          popup.querySelector('.inner-clickable')?.addEventListener('click', () => {
            clickPlot(ctrl, hs);
            // the popup is above the dialog and stays open while hovered
            if (ctrl.joining) popup.style.display = 'none';
          });
        });
        setTimeout(() => {
          (vnode.elm as HTMLElement).classList.remove('new');
        }, 20);
      },
    },
  });
}

function renderTooltip(hs: Hook | Seek, isAnon: boolean): string {
  const usr = isHook(hs) ? hs.u : hs.username;
  const prov = isHook(hs) ? hs.prov : hs.provisional;
  const color = (isHook(hs) ? hs.c : hs.color) || 'random';
  let html = '<div class="inner">';
  if (hs.rating) {
    const rank = !prov ? rankFromRating(hs.rating) : undefined;

    html += `<a class="opponent ulpt is text color-icon ${color}" href="/@/${usr}">`;
    html += `${rank ? rankTagHtml(rank) : ''}${usr} `;
    html += `(${hs.rating}${(isHook(hs) ? hs.prov : hs.provisional) ? '?' : ''})`;
    html += '</a>';
  } else {
    html += `<span class="opponent anon is text color-icon ${color}">${i18n('anonymousUser')}</span>`;
  }
  html += '<div class="inner-clickable">';
  html += `<div>${timeText(hs)}</div>`;
  html += `<div>${i18nPerf(hs.perf)}</div>`;
  html += `<div>${(isHook(hs) ? hs.ra : hs.mode) ? i18n('rated') : i18n('casual')}</div>`;
  const handicap = handicapText(hs);
  if (handicap) html += `<div class="handicap">${handicap}</div>`;
  if (hs.action === 'unjoinable')
    html += `<div class="not-allowed">${isAnon ? i18n('registeredJoinTheGame') : i18n('outsideYourRating')}</div>`;

  html += '</div>';
  html += '</div>';
  return html;
}

const xMarksHook = ['', '', '', '', '', '', ''];
const xMarksSeek = [1, 2, 3, 5, 7, 10, 14];

function xCoord(hs: Hook | Seek) {
  if (isHook(hs)) {
    const left = (hs.t * 90) / 3000 + 5;
    return Math.max(Math.min(left, 95), 0);
  } else {
    const oneSlice = 100 / (xMarksSeek.length + 1);
    // unlimited (or unknown) days go past the last label
    const found = hs.days ? xMarksSeek.indexOf(hs.days) : -1;
    const index = found >= 0 ? found + 1 : xMarksSeek.length + 1;
    return Math.min(oneSlice * index - 2, 95);
  }
}

function renderXAxis(tab: 'seeks' | 'real_time') {
  const tags: VNode[] = [];
  const values = tab === 'seeks' ? xMarksSeek : xMarksHook;
  const oneSlice = 100 / (values.length + 1);
  values.forEach((v, i) => {
    tags.push(
      h(
        'span.x.label',
        {
          attrs: { style: `left:${percents(oneSlice * (i + 1))}` },
        },
        `${v}`,
      ),
    );
    tags.push(
      h('div.grid.vert', {
        attrs: { style: `width:${percents(oneSlice * (i + 1))}` },
      }),
    );
  });
  return tags;
}

const yMarks = [1000, 1200, 1400, 1600, 1800, 2000];

function yCoord(hs: Hook | Seek): number {
  const isRated = isHook(hs) ? hs.ra : hs.mode;
  const r = hs.rating || 1500;
  const offset = 100 / (yMarks.length + 1);

  let height: number;
  if (r < 1000) height = ((r - 500) * 10) / 500;
  else if (r > 2000) height = yMarks.length * offset + ((r - 2000) * 10) / 500;
  else height = offset + ((r - 1000) * (100 - 2 * offset)) / 1000;

  return Math.max(Math.min(height, 95), 2) + (isRated ? 1.5 : -1.5);
}

function renderYAxis() {
  const tags: VNode[] = [];
  const oneSlice = 100 / (yMarks.length + 1);
  yMarks.forEach((v, i) => {
    tags.push(
      h(
        'span.y.label',
        {
          attrs: { style: `bottom:${percents(oneSlice * (i + 1))}` },
        },
        `${v}`,
      ),
    );
    tags.push(
      h('div.grid.horiz', {
        attrs: { style: `height:${percents(oneSlice * (i + 1))}` },
      }),
    );
  });
  return tags;
}

export function toggle(ctrl: LobbyController): VNode {
  return h('i.toggle', {
    key: 'set-mode-list',
    attrs: { title: i18n('list'), 'data-icon': icons.list, tabindex: 0, role: 'button' },
    hook: bindActivate('mousedown', () => ctrl.setMode('list'), ctrl.redraw),
  });
}

export function render(
  tab: 'seeks' | 'real_time',
  ctrl: LobbyController,
  hss: Seek[] | Hook[],
): VNode {
  // filter out overlappping seeks
  if (tab === 'seeks') {
    const seen: string[] = [];
    hss = (hss as Seek[]).filter(h => {
      const hash = [
        h.days || 'INF',
        h.mode,
        h.rating,
        h.handicap,
        h.action,
        h.variant,
        h.color,
        h.username,
      ].join('|');
      if (seen.includes(hash)) return false;
      seen.push(hash);
      return true;
    });
  }
  return h('div.hooks__chart', [
    h(
      'div.canvas',
      {
        hook: bindActivate(
          'click',
          el => {
            if (!el.classList.contains('plot')) return;
            if (tab === 'seeks') ctrl.clickSeek(el.id);
            else ctrl.clickHook(el.id);
          },
          ctrl.redraw,
        ),
      },
      hss.map(hook => renderPlot(ctrl, hook)),
    ),
    ...renderYAxis(),
    ...renderXAxis(tab),
  ]);
}
