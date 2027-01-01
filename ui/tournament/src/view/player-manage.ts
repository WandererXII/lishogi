import { icons } from 'common/icons';
import { modal } from 'common/modal';
import type { MaybeVNode } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../ctrl';
import { playerName } from './util';

export function playerManagementModal(ctrl: TournamentController): MaybeVNode {
  if (!ctrl.playerManagement) return;
  return modal({
    class: 'tour-modal.player-manage-modal',
    key: 'player-manage',
    content: [playerManagement(ctrl)],
    onClose() {
      ctrl.playerManagement = false;
      ctrl.redraw();
    },
  });
}

let toKick: LightUser | undefined;
function playerManagement(ctrl: TournamentController): VNode {
  // co-organizers can't kick the creator
  const canKick = !!toKick && (ctrl.isCreator() || toKick.id !== ctrl.data.createdBy);
  return h('div.player-manage', [
    h('h2.tour-modal__title', i18n('managePlayers')),
    h('div.player-manage__actions', [
      h('div.ban', [
        h('input', {
          attrs: { placeholder: i18n('username'), 'aria-label': i18n('username') },
          on: {
            input() {
              if (toKick) {
                toKick = undefined;
                ctrl.redraw();
              }
            },
          },
          hook: {
            destroy() {
              toKick = undefined;
            },
            insert(vnode) {
              requestAnimationFrame(() => {
                const el = vnode.elm as HTMLInputElement;
                window.lishogi.userAutocomplete(el, {
                  tour: ctrl.data.id,
                  focus: false,
                  selectExactOnEnter: true,
                  onSelect(v) {
                    toKick = v;
                    ctrl.redraw();
                  },
                });
              });
            },
          },
        }),
        h(
          'button.button.button-red',
          {
            attrs: { disabled: !canKick },
            class: {
              disabled: !canKick,
            },
            on: {
              click: () => {
                if (toKick && confirm(`${i18n('kickPlayer')}: ${toKick.name}`)) {
                  ctrl.playerKick(toKick.id);
                  toKick = undefined;
                  ctrl.redraw();
                }
              },
            },
          },
          i18n('kickPlayer'),
        ),
      ]),
      h(
        'button.button.button-empty.joining',
        {
          attrs: { disabled: ctrl.reloading === 'joining' },
          class: {
            'button-red': !ctrl.data.isClosed,
            'button-green': !!ctrl.data.isClosed,
            disabled: ctrl.reloading === 'joining',
          },
          on: {
            click: () => {
              ctrl.reloading = 'joining';
              ctrl.redraw();
              ctrl.closeJoining(!ctrl.data.isClosed);
            },
          },
        },
        ctrl.data.isClosed ? i18n('openJoining') : i18n('closeJoining'),
      ),
    ]),
    ctrl.data.candidates?.length ? renderCandidates(ctrl) : null,
    ctrl.data.denied?.length ? renderDenied(ctrl) : null,
  ]);
}

function renderCandidates(ctrl: TournamentController): MaybeVNode {
  return h('div.candidates', [
    h('h3.title', i18n('tournamentCandidates')),
    h(
      'div.table-wrap',
      h(
        'table.slist',
        h(
          'tbody',
          (ctrl.data.candidates || []).map(c => {
            // co-organizers can't deny the creator
            const canDecline = ctrl.isCreator() || c.id !== ctrl.data.createdBy;
            return h(
              'tr',
              {
                class: {
                  shaded: ctrl.shadedCandidates.includes(c.id),
                },
              },
              [
                h('td.name', renderUser(c)),
                h('td.actions', [
                  h(
                    'button.button.text',
                    {
                      attrs: {
                        'data-icon': icons.correct,
                        title: i18n('accept'),
                        disabled: !!ctrl.data.isFull,
                      },
                      class: { disabled: !!ctrl.data.isFull },
                      on: {
                        click: () => {
                          ctrl.processCandidate(c.id, true);
                        },
                      },
                    },
                    i18n('accept'),
                  ),
                  h('button.button.button-red', {
                    attrs: {
                      'data-icon': icons.cancel,
                      title: i18n('decline'),
                      disabled: !canDecline,
                    },
                    class: { disabled: !canDecline },
                    on: {
                      click: () => {
                        ctrl.processCandidate(c.id, false);
                      },
                    },
                  }),
                ]),
              ],
            );
          }),
        ),
      ),
    ),
  ]);
}

function renderDenied(ctrl: TournamentController) {
  return h('div.denied', [
    h('h3.title', i18n('kickedAndDeniedPlayers')),
    h(
      'div.table-wrap',
      h(
        'table.slist',
        h(
          'tbody',
          (ctrl.data.denied || []).map(d => {
            return h(
              'tr',
              {
                class: {
                  shaded: ctrl.shadedCandidates.includes(d.id),
                },
              },
              [
                h('td.name', renderUser(d)),
                h('td.actions', [
                  h('button.button', {
                    attrs: { 'data-icon': icons.reload, title: i18n('accept') },
                    on: {
                      click: () => {
                        ctrl.processCandidate(d.id, true);
                      },
                    },
                  }),
                ]),
              ],
            );
          }),
        ),
      ),
    ),
  ]);
}

function renderUser(user: LightUser) {
  return h(
    'a.ulpt.user-link',
    {
      attrs: { href: `/@/${user.name}` },
    },
    playerName(user),
  );
}
