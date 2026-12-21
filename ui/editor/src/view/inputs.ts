import { icons } from 'common/icons';
import { i18n } from 'i18n';
import { isHandicap } from 'shogiops/handicaps';
import {
  makeCsaHeader,
  makeCsaMoveOrDrop,
  normalizedCsaLines,
  parseCsaHeader,
  parseCsaMoveOrDrop,
} from 'shogiops/notation/game/csa';
import { makeKifHeader, normalizedKifLines, parseKifHeader } from 'shogiops/notation/game/kif';
import type { Position } from 'shogiops/position/position';
import { makeSfen, parseSfen } from 'shogiops/sfen';
import { h, type VNode } from 'snabbdom';
import type EditorCtrl from '../ctrl';

// an optional move number, then the destination square and the piece
const kifMoveRegex =
  /^(?:\d+[\s.。手目]+)?[▲△☗☖]?\s?(?:[\d１-９]{1,2}[一二三四五六七八九十]{1,2}|同)\s?[ぁ-ヿ一-龥]/;

function parseKif(kif: string): Position | undefined {
  const parsed = parseKifHeader(kif);
  if (parsed.isErr) return;

  // without a diagram the parser falls back to the start position, whatever the text is
  const lines = normalizedKifLines(kif);
  if (lines.some(l => l.startsWith('|'))) return parsed.value;
  const handicap = lines.find(l => l.startsWith('手合割：'))?.split('：')[1];
  const valid = handicap
    ? parsed.value.rules !== 'standard' ||
      handicap.startsWith('平手') ||
      isHandicap({ japaneseName: handicap })
    : lines.some(l => kifMoveRegex.test(l));
  return valid ? parsed.value : undefined;
}

function parseCsa(csa: string): Position | undefined {
  const lines = normalizedCsaLines(csa);
  const hasPosition = lines.some(l => l.startsWith('P'));
  const parsed = parseCsaHeader(hasPosition ? csa : `PI\n${csa}`);
  if (parsed.isErr) return;
  // Only infer the initial position if the first move is legal from it.
  if (!hasPosition) {
    const first = lines.find(l => /^[+-]./.test(l));
    if (!first || first[0] !== (parsed.value.turn === 'sente' ? '+' : '-')) return;
    const move = parseCsaMoveOrDrop(parsed.value, first);
    if (!move || !parsed.value.isLegal(move)) return;
    if (makeCsaMoveOrDrop(parsed.value, move) !== first.slice(1)) return;
  }
  return parsed.value;
}

function importPosition(
  ctrl: EditorCtrl,
  el: HTMLTextAreaElement,
  pos: Position | undefined,
): void {
  el.setCustomValidity(pos ? '' : i18n('invalidNotation'));
  if (pos) ctrl.setSfen(makeSfen(pos), pos.rules);
  else el.reportValidity();
}

const clearValidity = (e: Event): void => (e.target as HTMLTextAreaElement).setCustomValidity('');

export function inputs(ctrl: EditorCtrl, sfen: string): VNode | undefined {
  const pos = parseSfen(ctrl.rules, sfen, false);
  return h('div.copyables', [
    h('div.sfen', [
      h('strong', 'SFEN'),
      h('input.copyable', {
        attrs: {
          spellcheck: false,
        },
        props: {
          value: sfen,
        },
        on: {
          change(e) {
            const el = e.target as HTMLInputElement;
            const parsed = parseSfen(ctrl.rules, el.value.trim(), false);
            // the parser accepts more formats than setSfen
            if (el.reportValidity() && parsed.isOk) ctrl.setSfen(makeSfen(parsed.value));
          },
          input(e) {
            const el = e.target as HTMLInputElement;
            const valid = parseSfen(ctrl.rules, el.value.trim(), false).isOk;
            el.setCustomValidity(valid ? '' : i18n('invalidSfen'));
          },
          blur(e) {
            const el = e.target as HTMLInputElement;
            el.value = ctrl.getSfen();
            el.setCustomValidity('');
          },
        },
      }),
    ]),
    h('div.url', [
      h('strong.name', 'URL'),
      h('input.copyable.autoselect', {
        attrs: {
          readonly: true,
          spellcheck: false,
          value: ctrl.makeEditorUrl(sfen),
        },
      }),
    ]),
    h('div.kif', [
      h('strong', 'KIF'),
      h('textarea.copyable.autoselect', {
        attrs: {
          spellcheck: false,
        },
        props: {
          value: pos.isOk ? makeKifHeader(pos.value) : '',
        },
        on: { input: clearValidity, blur: clearValidity },
      }),
      h(
        'button.button.button-thin.action.text',
        {
          attrs: { 'data-icon': icons.play },
          on: {
            click: () => {
              const kifEl = document.querySelector(
                '.copyables .kif textarea',
              ) as HTMLTextAreaElement;
              importPosition(ctrl, kifEl, parseKif(kifEl.value));
            },
          },
        },
        i18n('importKif'),
      ),
    ]),
    ctrl.rules === 'standard'
      ? h('div.csa', [
          h('strong', 'CSA'),
          h('textarea.copyable.autoselect', {
            attrs: {
              spellcheck: false,
            },
            props: {
              value: pos.isOk ? makeCsaHeader(pos.value) : '',
            },
            on: { input: clearValidity, blur: clearValidity },
          }),
          h(
            'button.button.button-thin.action.text',
            {
              attrs: { 'data-icon': icons.play },
              on: {
                click: () => {
                  const csaEl = document.querySelector(
                    '.copyables .csa textarea',
                  ) as HTMLTextAreaElement;
                  importPosition(ctrl, csaEl, parseCsa(csaEl.value));
                },
              },
            },
            i18n('importCsa'),
          ),
        ])
      : null,
  ]);
}
