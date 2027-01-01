import { chatMembers, makeChat } from 'chat';
import { initAll } from 'common/mini-board';
import { richHTML } from 'common/rich-text';
import { type MaybeVNodes, onInsert } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import { actions, modals } from './actions';
import pairings from './pairings';
import players from './players';
import results from './results';
import status, { startedWithoutMe } from './status';
import * as util from './util';

export default function (ctrl: SimulCtrl): VNode {
  return h('main.simul', [
    h('aside.simul__side', {
      hook: onInsert(el => {
        el.replaceWith(ctrl.opts.side);
        if (ctrl.opts.chat) {
          makeChat(ctrl.opts.chat);
        }
      }),
    }),
    h(
      'div.simul__main.box',
      {
        hook: {
          postpatch() {
            initAll();
          },
        },
      },
      [
        h('div.box__top', [
          util.title(ctrl),
          h(
            'div.box__top__actions',
            ctrl.data.isCreated
              ? actions(ctrl)
              : h('div.state', ctrl.data.isRunning ? i18n('eventInProgress') : i18n('finished')),
          ),
        ]),
        ctrl.data.text
          ? h('div.simul__text', { key: 'text', hook: richHTML(ctrl.data.text) })
          : undefined,
        ...(ctrl.data.isCreated ? created(ctrl) : started(ctrl)),
      ],
    ),
    chatMembers(),
  ]);
}

// the bar of both has the same height, so nothing jumps when the simul starts
const created = (ctrl: SimulCtrl): MaybeVNodes => [status(ctrl), players(ctrl), modals(ctrl)];

const started = (ctrl: SimulCtrl): MaybeVNodes => [
  results(ctrl),
  ctrl.data.isRunning && ctrl.leftOut ? startedWithoutMe() : undefined,
  pairings(ctrl),
];
