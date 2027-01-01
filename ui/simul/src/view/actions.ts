import { icons } from 'common/icons';
import { modal } from 'common/modal';
import { getPerfIcon } from 'common/perf-icons';
import { bind, type MaybeVNode } from 'common/snabbdom';
import { ddloader } from 'common/spinner';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import xhr from '../xhr';

export const actions = (ctrl: SimulCtrl): VNode | VNode[] => {
  if (!ctrl.opts.userId) return signInButton();
  if (ctrl.createdByMe()) return hostButtons(ctrl);
  return ctrl.containsMe() ? withdrawButton(ctrl) : joinButton(ctrl);
};

export const modals = (ctrl: SimulCtrl): MaybeVNode => {
  if (ctrl.modal === 'variant') return variantModal(ctrl);
  if (ctrl.modal === 'start') return startModal(ctrl);
  return undefined;
};

const signInButton = () =>
  h(
    'a.button.text',
    {
      attrs: {
        'data-icon': icons.play,
        href: `/login?referrer=${window.location.pathname}`,
      },
    },
    i18n('signInToJoin'),
  );

const joinButton = (ctrl: SimulCtrl) => {
  const blocked = ctrl.teamBlock() || !!ctrl.data.isFull;
  return ctrl.loader === 'join'
    ? ddloader()
    : h(
        `button.button.text${blocked ? '.disabled' : ''}`,
        {
          key: 'join',
          attrs: {
            'data-icon': ctrl.data.isFull ? icons.cancel : icons.play,
            disabled: blocked,
          },
          hook: bind('click', () => {
            if (ctrl.data.variants.length === 1) ctrl.join(ctrl.data.variants[0]);
            else ctrl.openModal('variant');
          }),
        },
        ctrl.data.isFull
          ? i18n('simulIsFull')
          : ctrl.teamBlock() && ctrl.data.team
            ? i18nFormat('mustBeInTeam', ctrl.data.team.name)
            : i18n('join'),
      );
};

const withdrawButton = (ctrl: SimulCtrl) =>
  ctrl.loader === 'withdraw'
    ? ddloader()
    : h('button.button', { key: 'withdraw', hook: bind('click', ctrl.withdraw) }, i18n('withdraw'));

const hostButtons = (ctrl: SimulCtrl) => {
  const cannotStart = ctrl.accepted().length < 2 || ctrl.loader === 'start';
  return [
    h(
      'button.button.button-red.text',
      {
        attrs: {
          'data-icon': icons.cancel,
        },
        hook: bind('click', () => {
          if (confirm(`${i18n('delete')} - ${ctrl.data.name}`)) xhr.abort(ctrl.data.id);
        }),
      },
      i18n('cancel'),
    ),
    h(
      'button.button.button-green.text',
      {
        class: { disabled: cannotStart },
        attrs: {
          'data-icon': icons.play,
          disabled: cannotStart,
        },
        hook: bind('click', () => {
          if (ctrl.candidates().length) ctrl.openModal('start');
          else ctrl.start();
        }),
      },
      i18n('start'),
    ),
  ];
};

const variantModal = (ctrl: SimulCtrl) =>
  modal({
    class: 'continue-with',
    key: 'variant',
    content: [
      h('h2', i18n('chooseVariant')),
      ...ctrl.data.variants.map(variant =>
        h(
          'button.button',
          { hook: bind('click', () => ctrl.join(variant)) },
          h('span.text', { attrs: { 'data-icon': getPerfIcon(variant) } }, i18nVariant(variant)),
        ),
      ),
    ],
    onClose: ctrl.closeModal,
  });

const startModal = (ctrl: SimulCtrl) => {
  const nbAccepted = ctrl.accepted().length;
  const nbWaiting = ctrl.candidates().length;
  return modal({
    class: 'simul-start',
    key: 'start',
    content: [
      h('h2', i18nPluralSame('simulStartWithNbPlayers', nbAccepted)),
      // the last one may be accepted or withdraw while this is open
      h('p', nbWaiting ? i18nPluralSame('simulNbWontPlay', nbWaiting) : undefined),
      h('div.buttons', [
        h('button.button.button-empty', { hook: bind('click', ctrl.closeModal) }, i18n('cancel')),
        h(
          'button.button.button-green.text',
          {
            class: { disabled: nbAccepted < 2 },
            attrs: { 'data-icon': icons.play, disabled: nbAccepted < 2 },
            hook: bind('click', ctrl.start),
          },
          i18n('start'),
        ),
      ]),
    ],
    onClose: ctrl.closeModal,
  });
};
