import { randomNumber } from 'common/common';
import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
import { i18n, i18nPluralSame } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import type { Applicant } from '../interfaces';
import * as util from './util';

// one grid in the order the players joined: accepting or declining must not move anything
export default function (ctrl: SimulCtrl): VNode {
  const counts = [
    i18nPluralSame('simulNbAccepted', ctrl.accepted().length),
    i18nPluralSame('simulNbWaiting', ctrl.candidates().length),
  ];
  return h('div.simul__players', [
    h('div.head', [
      h('h2', [i18n('players'), h('span', counts.join(', '))]),
      ctrl.createdByMe() ? randomButton(ctrl) : undefined,
    ]),
    ctrl.data.applicants.length
      ? h(
          'div.tiles',
          ctrl.data.applicants.map(a => tile(ctrl, a)),
        )
      : h('div.empty', i18n('simulNobodyJoined')),
  ]);
}

const tile = (ctrl: SimulCtrl, { player, accepted }: Applicant): VNode => {
  const isHost = ctrl.createdByMe();
  return h(
    'div.tile',
    {
      key: player.id,
      class: { accepted, me: ctrl.opts.userId === player.id },
    },
    [
      h('div.who', [
        util.player(player, ctrl),
        h(
          'span.sub',
          [
            `${player.rating}${player.provisional ? '?' : ''}`,
            ctrl.data.variants.length > 1 ? ` · ${i18nVariant(player.variant)}` : undefined,
            !isHost && accepted ? [' · ', h('span.ok', i18n('simulAccepted'))] : undefined,
          ].flat(),
        ),
      ]),
      isHost ? decision(ctrl, player.id, accepted) : undefined,
    ],
  );
};

// both buttons are always there and share a cell, so the tile keeps its layout in every language
const decision = (ctrl: SimulCtrl, id: string, accepted: boolean): VNode =>
  h('div.decision', [
    h(
      'button.accept',
      {
        class: { off: accepted },
        attrs: { type: 'button', disabled: accepted || !!ctrl.data.isFull },
        hook: bind('click', () => ctrl.decide(id, true)),
      },
      i18n('accept'),
    ),
    h('button.decline', {
      class: { off: !accepted },
      attrs: {
        type: 'button',
        disabled: !accepted,
        'data-icon': icons.cancel,
        title: i18n('decline'),
      },
      hook: bind('click', () => ctrl.decide(id, false)),
    }),
  ]);

const randomButton = (ctrl: SimulCtrl): VNode =>
  h(
    'button.random',
    {
      attrs: { type: 'button', disabled: !ctrl.candidates().length || !!ctrl.data.isFull },
      hook: bind('click', () => {
        const candidates = ctrl.candidates();
        if (candidates.length)
          ctrl.acceptRandom(candidates[randomNumber(candidates.length)].player.id);
      }),
    },
    ctrl.data.isFull ? i18n('simulIsFull') : i18n('simulAcceptRandom'),
  );
