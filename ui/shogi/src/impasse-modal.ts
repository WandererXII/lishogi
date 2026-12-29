import { icons } from 'common/icons';
import { modal } from 'common/modal';
import type { MaybeVNode } from 'common/snabbdom';
import { i18n } from 'i18n';
import type { Rules } from 'shogiops/types';
import { h, type VNode } from 'snabbdom';
import {
  type ImpasseInfo,
  impasseInfo,
  impasseNecessaryEnteredPieces,
  impasseNecessaryGoteScore,
  impasseNecessarySenteScore,
} from './impasse';

interface ImpasseModalOpts {
  rules: Rules;
  sfen: Sfen;
  initialSfen?: Sfen;
  names: Record<Color, string>;
  onClose(): void;
}

export function impasseModal(opts: ImpasseModalOpts): MaybeVNode {
  const info = impasseInfo(opts.rules, opts.sfen, opts.initialSfen);
  if (!info) return null;

  return modal({
    class: 'impasse-help',
    onClose: opts.onClose,
    content: [
      h('div.impasse-wrap', [
        h(
          'h4',
          h(
            'a.text',
            { attrs: { 'data-icon': icons.infoCircle, href: '/page/impasse', target: '_blank' } },
            i18n('impasse'),
          ),
        ),
        h('div.impasse', [
          side('sente', opts.names.sente, info.sente, impasseNecessarySenteScore),
          side('gote', opts.names.gote, info.gote, impasseNecessaryGoteScore),
        ]),
      ]),
    ],
  });
}

function side(color: Color, name: string, info: ImpasseInfo, necessaryScore: number): VNode {
  return h(`div.color-icon.${color}`, [
    h('span', name),
    h('ul.impasse-list', [
      h('li', [
        `${i18n('enteringKing')}: `,
        h(`span${info.king ? '.good' : ''}`, {
          attrs: { 'data-icon': info.king ? icons.correct : icons.cancel },
        }),
      ]),
      count(i18n('invadingPieces'), info.nbOfPieces, impasseNecessaryEnteredPieces),
      count(i18n('totalImpasseValue'), info.pieceValue, necessaryScore),
    ]),
  ]);
}

const count = (label: string, value: number, necessary: number): VNode =>
  h('li', [`${label}: `, h(`span${value >= necessary ? '.good' : ''}`, `${value}/${necessary}`)]);
