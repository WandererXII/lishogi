import { boolSetting } from 'common/bool-setting';
import { notEmpty } from 'common/common';
import { onDropdownDismiss } from 'common/dropdown-menu';
import { icons } from 'common/icons';
import { editor, encodeSfen, setup } from 'common/links';
import { modal } from 'common/modal';
import { bind, bindNonPassive, dataIcon, type MaybeVNodes } from 'common/snabbdom';
import { imported } from 'game/game';
import { i18n } from 'i18n';
import { hasImpasse } from 'shogi/impasse';
import { h, type VNode } from 'snabbdom';
import type { AutoplayDelay } from './autoplay';
import type AnalyseCtrl from './ctrl';
import * as kifExport from './notation-export';

interface AutoplaySpeed {
  name: string;
  delay: AutoplayDelay;
}

const baseSpeeds: AutoplaySpeed[] = [
  {
    name: i18n('fast'),
    delay: 1000,
  },
  {
    name: i18n('slow'),
    delay: 5000,
  },
];

const realtimeSpeed: AutoplaySpeed = {
  name: i18n('realtimeReplay'),
  delay: 'realtime',
};

const cplSpeed: AutoplaySpeed = {
  name: i18n('byCPL'),
  delay: 'cpl',
};

function deleteButton(ctrl: AnalyseCtrl, userId: string | null): VNode | undefined {
  const g = ctrl.data.game;
  if (imported(ctrl.data) && g.importedBy && g.importedBy === userId)
    return h(
      'form.delete',
      {
        attrs: {
          method: 'post',
          action: `/${g.id}/delete`,
        },
        hook: bindNonPassive('submit', _ => confirm(i18n('deleteThisImportedGame'))),
      },
      [
        h(
          'button.button.button-red.text',
          {
            attrs: {
              type: 'submit',
              'data-icon': icons.trashBin,
            },
          },
          i18n('delete'),
        ),
      ],
    );
  return;
}

function autoplayButtons(ctrl: AnalyseCtrl): VNode {
  const d = ctrl.data;
  const speeds = [
    ...baseSpeeds,
    ...(d.clock && notEmpty(d.game.moveCentis) ? [realtimeSpeed] : []),
    ...(d.analysis ? [cplSpeed] : []),
  ];
  return h(
    'div.autoplay',
    speeds.map(speed => {
      return h(
        'a.button.button-empty',
        {
          hook: bind('click', () => ctrl.togglePlay(speed.delay), ctrl.redraw),
        },
        speed.name,
      );
    }),
  );
}

function hiddenInput(name: string, value: string) {
  return h('input', {
    attrs: { type: 'hidden', name, value },
  });
}

function studyButton(ctrl: AnalyseCtrl) {
  if (ctrl.study || ctrl.ongoing) return;
  else if (!ctrl.synthetic)
    return h(
      'button',
      {
        attrs: {
          'data-icon': icons.study,
          disabled: !document.body.dataset.user,
        },
        hook: bind('click', _ => {
          ctrl.actionMenu.open = false;
          ctrl.studyModal(true);
          ctrl.redraw();
        }),
      },
      i18n('toStudy'),
    );
  else
    return h(
      'form',
      {
        attrs: {
          method: 'post',
          action: '/study/as',
        },
        hook: bind('submit', e => {
          const kifInput = (e.target as HTMLElement).querySelector(
            'input[name=notation]',
          ) as HTMLInputElement;
          if (kifInput) kifInput.value = kifExport.renderFullKif(ctrl);
        }),
      },
      [
        hiddenInput('notation', ''),
        hiddenInput('orientation', ctrl.shogiground.state.orientation),
        hiddenInput('variant', ctrl.data.game.variant.key),
        hiddenInput('sfen', ctrl.tree.root.sfen),
        h(
          'button',
          {
            attrs: {
              type: 'submit',
              'data-icon': icons.study,
            },
          },
          i18n('toStudy'),
        ),
      ],
    );
}

export class Ctrl {
  open = false;
  unbind?: () => void;
  toggle = (): boolean => {
    this.open = !this.open;
    return this.open;
  };
}

export function view(ctrl: AnalyseCtrl): VNode {
  const d = ctrl.data;
  const canContinue = !ctrl.ongoing;
  const tools: MaybeVNodes = [
    h('div.action-menu__tools', [
      h(
        'a',
        {
          hook: bind('click', ctrl.flip),
          attrs: dataIcon(icons.loop),
        },
        i18n('flipBoard'),
      ),
      ctrl.ongoing
        ? null
        : h(
            'a',
            {
              attrs: {
                href: d.userAnalysis
                  ? editor(d.game.variant.key, ctrl.node.sfen, ctrl.shogiground.state.orientation)
                  : `/${d.game.id}/edit?sfen=${encodeSfen(ctrl.node.sfen, true)}&orientation=${ctrl.bottomColor()}`,
                rel: 'nofollow',
                'data-icon': icons.pencil,
              },
            },
            i18n('boardEditor'),
          ),
      canContinue
        ? h(
            'a',
            {
              hook: bind('click', _ => {
                ctrl.actionMenu.open = false;
                ctrl.continueWith = !ctrl.continueWith;
                ctrl.redraw();
              }),
              attrs: dataIcon(icons.challenge),
            },
            i18n('continueFromHere'),
          )
        : null,
      hasImpasse(d.game.variant.key)
        ? h(
            'button',
            {
              attrs: { type: 'button', 'data-icon': icons.book },
              hook: bind('click', () => {
                ctrl.actionMenu.open = false;
                ctrl.impasseHelp = true;
                ctrl.redraw();
              }),
            },
            i18n('impasse'),
          )
        : null,
      !ctrl.study && ctrl.mainline.some(node => node.children.length > 1)
        ? h(
            'button',
            {
              attrs: dataIcon(icons.trashBin),
              hook: bind(
                'click',
                () => {
                  if (!confirm(`${i18n('clearVariations')}?`)) return;
                  ctrl.actionMenu.open = false;
                  ctrl.clearVariations();
                },
                ctrl.redraw,
              ),
            },
            i18n('clearVariations'),
          )
        : null,
      studyButton(ctrl),
    ]),
  ];

  const menu = ctrl.actionMenu;
  const settings = [
    ctrl.ceval.possible && ctrl.ceval.allowed()
      ? boolSetting(
          {
            id: 'all',
            name: i18n('computerAnalysis'),
            title: 'Z',
            checked: ctrl.showComputer(),
            change: ctrl.toggleComputer,
          },
          ctrl.redraw,
        )
      : null,
  ];

  return h(
    'div.dropdown-menu.dropdown-menu--up.action-menu',
    {
      hook: {
        insert(vnode) {
          const panel = vnode.elm as HTMLElement;
          const triggers = Array.from(
            panel.parentElement!.querySelectorAll<HTMLElement>('[data-act="menu"]'),
          );
          menu.unbind = onDropdownDismiss(panel, triggers, () => {
            menu.open = false;
            ctrl.redraw();
          });
        },
        destroy: () => menu.unbind?.(),
      },
    },
    tools
      .concat(deleteButton(ctrl, ctrl.opts.userId))
      .concat(settings)
      .concat(ctrl.mainline.length > 4 ? [h('h2', i18n('replayMode')), autoplayButtons(ctrl)] : []),
  );
}

export function continueWithModal(ctrl: AnalyseCtrl): VNode {
  return modal({
    class: 'continue-with',
    onClose() {
      ctrl.continueWith = false;
      ctrl.redraw();
    },
    content: [
      h(
        'a.button',
        {
          class: {
            disabled: ['chushogi', 'annanshogi'].includes(ctrl.data.game.variant.key),
          },
          attrs: {
            href: setup('/', ctrl.data.game.variant.key, ctrl.node.sfen, 'ai'),
            rel: 'nofollow',
          },
        },
        i18n('playWithTheMachine'),
      ),
      h(
        'a.button',
        {
          attrs: {
            href: setup('/', ctrl.data.game.variant.key, ctrl.node.sfen, 'friend'),
            rel: 'nofollow',
          },
        },
        i18n('playWithAFriend'),
      ),
    ],
  });
}
