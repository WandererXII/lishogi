import { type BoolSetting, boolSetting } from 'common/bool-setting';
import { useJapanese } from 'common/common';
import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { engineModels, modelLabel } from './nets';
import type { CevalCtrl } from './types';

function range(
  id: string,
  label: string,
  value: number,
  min: number,
  max: number,
  write: (v: number) => void,
  display = `${value} / ${max}`,
): VNode {
  return h('div.setting', [
    h('label', { attrs: { for: id } }, label),
    h(`input#${id}`, {
      attrs: { type: 'range', min, max, value, disabled: max <= min },
      hook: bind('input', e => write((e.target as HTMLInputElement).valueAsNumber)),
    }),
    h('span.range-value', display),
  ]);
}

function model(ceval: CevalCtrl): VNode {
  return h('label.setting', [
    useJapanese() ? 'エンジン' : 'Engine',
    h(
      'select',
      {
        hook: bind('change', e => {
          const select = e.target as HTMLSelectElement;
          if (!ceval.selectModel(engineModels[select.selectedIndex])) select.value = ceval.model;
        }),
      },
      engineModels.map(value =>
        h(
          'option',
          {
            attrs: { value, selected: value === ceval.model },
          },
          modelLabel(value),
        ),
      ),
    ),
  ]);
}

function options(ceval: CevalCtrl): VNode[] {
  const toggle = (setting: BoolSetting) => boolSetting(setting, ceval.redraw);
  const settings: VNode[] = [];
  if (ceval.supportsNnue) settings.push(model(ceval));
  if (ceval.technology !== 'none') {
    settings.push(
      range('ceval-multipv', i18n('multipleLines'), Number(ceval.multiPv()), 0, 5, v => {
        ceval.multiPv(v);
        ceval.restart(true);
      }),
    );
  }
  settings.push(
    toggle({
      id: 'shapes',
      name: i18n('bestMoveArrow'),
      checked: ceval.showAutoShapes(),
      change(v) {
        ceval.showAutoShapes(v);
        ceval.setAutoShapes();
      },
    }),
    toggle({
      id: 'gauge',
      name: i18n('evaluationGauge'),
      checked: ceval.showGauge(),
      change: ceval.showGauge,
    }),
    toggle({
      id: 'move-annotation',
      name: i18n('moveAnnotation'),
      checked: ceval.showMoveAnnotation(),
      change(v) {
        ceval.showMoveAnnotation(v);
        ceval.setAutoShapes();
      },
    }),
  );
  if (ceval.technology === 'none') return settings;

  const hash = ceval.hashSize();
  settings.push(
    h('details', [
      h('summary', i18n('advancedSettings')),
      toggle({
        id: 'infinite',
        name: i18n('infiniteAnalysis'),
        title: i18n('removesTheDepthLimit'),
        checked: ceval.infinite(),
        change(v) {
          ceval.infinite(v);
          ceval.restart();
        },
      }),
      toggle({
        id: 'enteringKingRule',
        name: i18n('impasse'),
        checked: ceval.enteringKingRule(),
        change(v) {
          ceval.enteringKingRule(v);
          ceval.restart(true);
        },
      }),
      range('ceval-threads', i18n('cpus'), ceval.threads(), 1, ceval.maxThreads, v => {
        ceval.setThreads(v);
        ceval.restart();
      }),
      range(
        'ceval-memory',
        i18n('memory'),
        Math.floor(Math.log2(hash)),
        4,
        Math.floor(Math.log2(ceval.maxHashSize)),
        v => {
          ceval.setHashSize(2 ** v);
          ceval.restart();
        },
        hash < 1024 ? `${hash} MB` : `${hash / 1024} GB`,
      ),
    ]),
  );
  return settings;
}

export function settings(ceval: CevalCtrl): VNode[] {
  return ceval.settingsMenu('ceval-settings', i18n('computerAnalysis'), icons.gear, () =>
    options(ceval),
  );
}
