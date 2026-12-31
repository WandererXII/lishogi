import { icons } from 'common/icons';
import { modalJs } from 'common/modal';
import type { MaybeVNodes } from 'common/snabbdom';
import { ddloader } from 'common/spinner';
import { escapeHtml } from 'common/string';
import { i18n } from 'i18n';
import { engineName } from 'shogi/engine-name';
import { h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import type { NotationOption, Panel } from '../post-game';
import * as util from '../util';

const gifVariants: VariantKey[] = ['standard', 'checkshogi'];

const tabs: Record<Panel, { title: string; icon: string }> = {
  'computer-analysis': { title: i18n('computerAnalysis'), icon: icons.barChart },
  'move-times': { title: i18n('moveTimes'), icon: icons.clock },
  'game-export': { title: i18n('export'), icon: icons.share },
};

const contents: Record<Panel, (ctrl: RoundController) => MaybeVNodes> = {
  'computer-analysis': computerAnalysis,
  'move-times': moveTimes,
  'game-export': gameExport,
};

export function renderPostGame(ctrl: RoundController): VNode {
  const { postGame } = ctrl;
  if (!postGame.enabled()) return h('div.round__postgame');
  const active = postGame.activePanel();
  const panels = postGame.panels();
  return h('div.round__postgame', [
    h(
      'div.round__postgame__menu.tabs-horiz',
      panels.map(panel =>
        h(
          'span',
          {
            key: panel,
            class: { active: panel === active },
            attrs: { title: tabs[panel].title, 'data-icon': tabs[panel].icon },
            hook: util.bind('click', () => postGame.setPanel(panel)),
          },
          h('span.tabs-horiz__label', tabs[panel].title),
        ),
      ),
    ),
    h(
      'div.round__postgame__panels',
      panels.map(panel =>
        h(
          `div.${panel}`,
          { key: panel, class: { active: panel === active } },
          postGame.wasOpened(panel) ? contents[panel](ctrl) : [],
        ),
      ),
    ),
  ]);
}

function chart(name: string, start: (el: HTMLCanvasElement) => void): VNode {
  return h('div.chart-container', { key: name }, h('canvas', { hook: util.onInsert(start) }));
}

function computerAnalysis(ctrl: RoundController): MaybeVNodes {
  const { postGame } = ctrl;
  const { variant, initialSfen } = ctrl.data.game;
  if (!postGame.requested && !postGame.analysis)
    return [
      h(
        'button.button.text',
        {
          key: 'request',
          attrs: { type: 'button', 'data-icon': icons.barChart },
          hook: util.bind('click', postGame.requestAnalysis),
        },
        i18n('requestAComputerAnalysis'),
      ),
    ];
  return [
    chart('acpl', postGame.startAcplChart),
    postGame.analysed()
      ? null
      : h('div.chart-loader', { key: 'loader' }, [
          h('span', [engineName(variant.key, initialSfen), h('br'), i18n('serverAnalysis')]),
          ddloader(),
        ]),
  ];
}

function moveTimes(ctrl: RoundController): MaybeVNodes {
  return [chart('move-times', ctrl.postGame.startMoveTimesChart)];
}

function gameExport(ctrl: RoundController): MaybeVNodes {
  const { postGame } = ctrl;
  const { id, variant } = ctrl.data.game;
  const options: { key: NotationOption; label: string; disabled?: boolean }[] = [
    { key: 'clocks', label: i18n('clock') },
    { key: 'evals', label: i18n('search:analysis'), disabled: !postGame.analysed() },
    { key: 'shiftJis', label: 'SHIFT-JIS' },
  ];
  const params = options.map(({ key }) => `${key}=${postGame.notationOption(key) ? 1 : 0}`);
  const notationUrl = (...extra: string[]) =>
    `/game/export/${id}?${[...extra, ...params].join('&')}`;
  return [
    h('div.game-export__fields', [
      h('div.field', [
        h('label.field__label', { attrs: { for: 'game-export-sfen' } }, 'SFEN'),
        h('div.field__value', [
          h('input#game-export-sfen.autoselect', {
            attrs: { type: 'text', readonly: true, spellcheck: 'false', value: ctrl.node.sfen },
          }),
          h('button.copy', {
            attrs: {
              type: 'button',
              title: i18n('study:copyToClipboard'),
              'data-icon': icons.copy,
              'data-rel': 'game-export-sfen',
            },
          }),
        ]),
      ]),
    ]),
    h('div.game-export__section', [
      h(
        'div.game-export__options',
        options.map(({ key, label, disabled }) =>
          h('label', [
            h('input', {
              attrs: {
                type: 'checkbox',
                checked: postGame.notationOption(key),
                disabled: !!disabled,
              },
              hook: util.bind('change', e =>
                postGame.setNotationOption(key, (e.target as HTMLInputElement).checked),
              ),
            }),
            label,
          ]),
        ),
      ),
      h('div.game-export__actions', [
        link(i18n('kif'), icons.download, notationUrl()),
        link(i18n('csa'), icons.download, notationUrl('csa=1'), variant.key !== 'standard'),
      ]),
    ]),
    h('div.game-export__section', [
      h('div.game-export__actions', [
        link(
          'GIF',
          icons.share,
          gifUrl(id, ctrl.data.player.color),
          !gifVariants.includes(variant.key),
          true,
        ),
        h(
          'button.text',
          {
            attrs: {
              type: 'button',
              'data-icon': icons.screenFull,
              title: i18n('embedInYourWebsite'),
            },
            hook: util.bind('click', () => embedModal(id)),
          },
          'HTML',
        ),
      ]),
    ]),
  ];
}

function link(text: string, icon: string, href: string, disabled = false, blank = false): VNode {
  return h(
    'a.text',
    { class: { disabled }, attrs: { 'data-icon': icon, href, ...(blank && { target: '_blank' }) } },
    text,
  );
}

const gifUrl = (id: string, color: Color): string =>
  `${document.body.dataset.assetUrl}/game/export/gif/${color}/${id}.gif`;

function embedModal(id: string): void {
  const url = `${location.origin}/embed/${id}?theme=auto&bg=auto${location.hash}`;
  const iframe = `<iframe src="${url}"\nwidth="600" height="371" frameborder="0"></iframe>`;
  modalJs({
    class: 'modal-embed',
    content: `<strong style="font-size:1.5em">HTML</strong>
      <br>
      <br>
      <pre>${escapeHtml(iframe)}</pre>
      <br>
      ${iframe}
      <br>
      <br>
      <a class="text" data-icon="${icons.infoCircle}" href="/developers#embed-game">
        ${i18n('study:readMoreAboutEmbedding')}
      </a>`,
  });
}
