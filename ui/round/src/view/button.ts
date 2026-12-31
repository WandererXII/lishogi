import { onDropdownDismiss } from 'common/dropdown-menu';
import { icons } from 'common/icons';
import { isCol1 } from 'common/mobile';
import type { MaybeVNode, MaybeVNodes } from 'common/snabbdom';
import { ddloader } from 'common/spinner';
import * as game from 'game';
import { game as gameRoute } from 'game/router';
import * as status from 'game/status';
import { studyModal } from 'game/view/post-game-study';
import { i18n, i18nFormat, i18nPluralSame, i18nVdomPlural } from 'i18n';
import { hasImpasse } from 'shogi/impasse';
import { isHandicap } from 'shogiops/handicaps';
import { initialSfen } from 'shogiops/sfen';
import { type Hooks, h, type VNode } from 'snabbdom';
import type RoundController from '../ctrl';
import type { RoundData } from '../interfaces';
import * as util from '../util';

function studyAdvancedButton(ctrl: RoundController): VNode | null {
  const d = ctrl.data;
  return game.replayable(d) && ctrl.data.player.user
    ? h(
        'a.fbt.new-study-button',
        {
          hook: util.bind('click', _ => {
            ctrl.openStudyModal = true;
            ctrl.redraw();
          }),
        },
        '+',
      )
    : null;
}

function studyModalWrap(ctrl: RoundController) {
  return studyModal(ctrl.data.game.id, ctrl.shogiground.state.orientation, () => {
    ctrl.openStudyModal = false;
    ctrl.redraw();
  });
}

let loadingStudy = false;
let initiatedStudy = false;
function studyButton(ctrl: RoundController): VNode | null {
  const d = ctrl.data;
  const isAnon = !ctrl.data.player.user;
  const withAnonOrAnon = !ctrl.data.opponent.user || isAnon;
  const title = withAnonOrAnon
    ? i18n('postGameStudy')
    : ctrl.data.player.spectator
      ? i18n('studyOfPlayers')
      : i18n('studyWithOpponent');
  return game.replayable(d)
    ? h('div.post-game-study', [
        ctrl.postGameStudyOffer && !loadingStudy
          ? h(
              'button.post-game-study-decline',
              {
                attrs: {
                  'data-icon': icons.cancel,
                  title: i18n('decline'),
                },
                hook: util.bind('click', () => {
                  ctrl.postGameStudyOffer = false;
                  ctrl.redraw();
                }),
              },
              ctrl.nvui ? i18n('decline') : '',
            )
          : null,
        d.game.postGameStudy && !loadingStudy
          ? h(
              'a.fbt',
              {
                class: {
                  glowing: ctrl.postGameStudyOffer && !loadingStudy && !initiatedStudy,
                },
                attrs: { href: `/study/${d.game.postGameStudy}` },
                hook: util.bind('click', () => {
                  ctrl.postGameStudyOffer = false;
                }),
              },
              h('span', title),
            )
          : h(
              'form',
              {
                attrs: {
                  method: 'post',
                  action: `/study/post-game-study/${d.game.id}`,
                },
                hook: util.bind('submit', () => {
                  setTimeout(() => {
                    loadingStudy = false;
                    ctrl.redraw();
                  }, 2500);
                  loadingStudy = true;
                  initiatedStudy = true;
                  ctrl.redraw();
                }),
              },
              [
                h(
                  'button.fbt',
                  {
                    class: {
                      inactive: loadingStudy,
                    },
                    attrs: {
                      type: 'submit',
                      disabled: !!ctrl.data.player.spectator || isAnon,
                    },
                  },
                  loadingStudy ? ddloader() : title,
                ),
              ],
            ),
        loadingStudy ? null : studyAdvancedButton(ctrl),
      ])
    : null;
}

function analysisButton(ctrl: RoundController): VNode | null {
  const d = ctrl.data;
  return game.replayable(d) && isCol1()
    ? h(
        'a.fbt.text.analysis-button',
        {
          attrs: {
            href: `/${d.game.id}/${d.player.color}`,
            'data-icon': icons.microscope,
          },
        },
        i18n('analysis'),
      )
    : null;
}

// handicap rematches keep the sides
function rematchUrl(d: RoundData): string {
  const handicap = isHandicap({ rules: d.game.variant.key, sfen: d.game.initialSfen });
  return gameRoute(d.game.rematch!, (handicap ? d.player : d.opponent).color);
}

function canRematch(d: RoundData): boolean {
  return (
    d.opponent.onGame ||
    (!d.clock && !!((d.player.user && d.opponent.user) || d.opponent.offeringRematch))
  );
}

function rematchButtons(ctrl: RoundController): MaybeVNodes {
  const d = ctrl.data;
  const me = !!d.player.offeringRematch;
  const them = !!d.opponent.offeringRematch;
  return [
    them
      ? h(
          'button.rematch-decline',
          {
            attrs: {
              'data-icon': icons.cancel,
              title: i18n('decline'),
            },
            hook: util.bind('click', () => {
              ctrl.socket.send('rematch-no');
            }),
          },
          ctrl.nvui ? i18n('decline') : '',
        )
      : null,
    h(
      'button.fbt.rematch.text',
      {
        class: {
          me,
          glowing: them,
          'rubber-band': them,
          disabled: !me && !canRematch(d),
        },
        attrs: {
          'data-icon': icons.challenge,
          title: them
            ? i18n('yourOpponentWantsToPlayANewGameWithYou')
            : me
              ? i18n('rematchOfferSent')
              : false,
        },
        hook: util.bind(
          'click',
          () => {
            const d = ctrl.data;
            if (d.game.rematch) location.href = rematchUrl(d);
            else if (d.player.offeringRematch) {
              d.player.offeringRematch = false;
              ctrl.socket.send('rematch-no');
            } else if (d.opponent.onGame || (!d.clock && d.opponent.offeringRematch)) {
              d.player.offeringRematch = true;
              ctrl.socket.send('rematch-yes');
            } else if (canRematch(d)) ctrl.challengeRematch();
          },
          ctrl.redraw,
        ),
      },
      [me ? ddloader() : h('span', i18n('rematch'))],
    ),
  ];
}

// just to get the same height for ddloader
export function hidden(): VNode {
  return h(
    'button.fbt.hidden',
    {
      attrs: {
        disabled: true,
      },
    },
    [h('span', util.justIcon('J'))],
  );
}

export function resume(ctrl: RoundController): MaybeVNode {
  if (!status.paused(ctrl.data)) return null;
  const d = ctrl.data;
  const me = !!d.player.offeringResume;
  const them = !!d.opponent.offeringResume;
  return h('div.resume-button', [
    them
      ? h(
          'button.resume-decline',
          {
            attrs: {
              'data-icon': icons.cancel,
              title: i18n('decline'),
            },
            hook: util.bind('click', () => {
              ctrl.socket.send('resume-no');
            }),
          },
          ctrl.nvui ? i18n('decline') : '',
        )
      : null,
    h(
      'button.fbt.resume.sente',
      {
        class: {
          me,
          glowing: them,
          'rubber-band': them,
          disabled: !me && !(d.opponent.onGame || (!d.clock && d.player.user && d.opponent.user)),
        },
        attrs: {
          title: them
            ? i18n('yourOpponentProposesResumption')
            : me
              ? i18n('resumptionOfferSent')
              : '',
        },
        hook: util.bind(
          'click',
          () => {
            const d = ctrl.data;
            if (d.player.offeringResume) {
              d.player.offeringResume = false;
              ctrl.socket.send('resume-no');
            } else if (d.opponent.onGame) {
              d.player.offeringResume = true;
              ctrl.socket.send('resume-yes');
            }
          },
          ctrl.redraw,
        ),
      },
      [me ? ddloader() : h('span', them ? i18n('acceptResumption') : i18n('offerResumption'))],
    ),
  ]);
}

interface ActionButton {
  klass: string;
  icon: string;
  label: string;
  onclick: () => void;
  disabled?: boolean;
  active?: boolean;
  confirming?: () => boolean;
}

function actionButton(ctrl: RoundController, o: ActionButton): VNode {
  const confirming = !!o.confirming?.();
  return h(
    `button.text.${o.klass}`,
    {
      class: { confirming, active: !!o.active },
      attrs: {
        type: 'button',
        disabled: !!o.disabled,
        'data-icon': !ctrl.nvui && o.icon,
      },
      hook: util.bind('click', e => {
        o.onclick();
        // keeps the menu open until confirmed
        if (o.confirming?.()) e.stopPropagation();
      }),
    },
    confirming ? i18n('confirm') : o.label,
  );
}

export function abortOrResign(ctrl: RoundController): VNode {
  return game.abortable(ctrl.data)
    ? actionButton(ctrl, {
        klass: 'fbt.fbt-red.abort',
        icon: icons.cancel,
        label: i18n('abortGame'),
        onclick: ctrl.abort,
        confirming: () => ctrl.isConfirming('abort'),
      })
    : actionButton(ctrl, {
        klass: 'fbt.fbt-red.resign',
        icon: icons.surrender,
        label: i18n('resign'),
        onclick: () => ctrl.resign(true),
        disabled: !game.resignable(ctrl.data),
        confirming: () => ctrl.isConfirming('resign'),
      });
}

function zenButton(ctrl: RoundController): VNode {
  const active = document.body.classList.contains('zen');
  return h(
    'button.text.zen',
    {
      class: { active },
      attrs: {
        type: 'button',
        'data-icon': icons.correct,
        'aria-pressed': `${active}`,
        title: i18nFormat('keyboardX', 'z'),
      },
      hook: util.bind('click', () => window.lishogi.pubsub.emit('zen'), ctrl.redraw),
    },
    i18n('preferences:zenMode'),
  );
}

function menuActions(ctrl: RoundController): VNode[] {
  const d = ctrl.data;
  return [
    actionButton(ctrl, {
      klass: 'takeback-yes',
      icon: icons.back,
      label: i18n('proposeATakeback'),
      onclick: ctrl.takebackYes,
      disabled: !game.takebackable(d),
    }),
    ctrl.showImpasseButton()
      ? actionButton(ctrl, {
          klass: 'impasse',
          icon: icons.book,
          label: i18n('impasse'),
          onclick: () => {
            ctrl.impasseHelp = !ctrl.impasseHelp;
            ctrl.redraw();
          },
          disabled: !hasImpasse(d.game.variant.key),
          active: ctrl.impasseHelp,
        })
      : null,
    ctrl.showDrawButton()
      ? actionButton(ctrl, {
          klass: 'draw-yes',
          icon: icons.draw,
          label: i18n('offerDraw'),
          onclick: () => ctrl.offerDraw(true),
          disabled: !ctrl.canOfferDraw(),
          confirming: () => ctrl.isConfirming('draw'),
        })
      : null,
    ctrl.showPauseButton() && game.adjournableEvent(d)
      ? actionButton(ctrl, {
          klass: 'pause-yes',
          icon: icons.pause,
          label: i18n('offerAdjournment'),
          onclick: ctrl.offerPause,
          disabled: !ctrl.canOfferPause(),
          confirming: () => ctrl.isConfirming('pause'),
        })
      : null,
    !ctrl.nvui && ctrl.isPlaying() ? zenButton(ctrl) : null,
  ].filter((b): b is VNode => !!b);
}

export function actionsMenu(ctrl: RoundController): VNode[] {
  return ctrl.nvui
    ? menuActions(ctrl)
    : ctrl.actionsMenu('dropdown-menu--up.round-actions', i18n('menu'), icons.ellipsis, () =>
        menuActions(ctrl),
      );
}

export function hasActions(ctrl: RoundController): boolean {
  const d = ctrl.data;
  return (
    !d.player.spectator &&
    game.playable(d) &&
    !(ctrl.showPauseButton() && status.prepaused(d)) &&
    !ctrl.loading &&
    !ctrl.redirecting
  );
}

// the actions menu for the board controls, one column has it next to the resign button
export function boardMenu(ctrl: RoundController): MaybeVNode {
  const menu = ctrl.boardMenu;
  if (!menu.open || !hasActions(ctrl)) return;
  const close = () => {
    menu.open = false;
    ctrl.redraw();
  };
  return h(
    'div.dropdown-menu.dropdown-menu--up.round-actions',
    {
      hook: {
        insert(vnode) {
          const panel = vnode.elm as HTMLElement;
          const triggers = Array.from(
            panel.parentElement!.querySelectorAll<HTMLElement>('[data-act="menu"]'),
          );
          panel.addEventListener('click', close);
          menu.unbind = onDropdownDismiss(panel, triggers, close);
        },
        destroy() {
          menu.open = false;
          menu.unbind?.();
        },
      },
    },
    menuActions(ctrl),
  );
}

export function opponentGone(ctrl: RoundController): MaybeVNode {
  const gone = ctrl.opponentGone();
  return gone === true
    ? h('div.suggestion', { key: 'gone' }, [
        h('p', { hook: onSuggestionHook }, i18n('opponentLeftChoices')),
        h(
          'button.button',
          {
            hook: util.bind('click', () => ctrl.socket.sendLoading('resign-force')),
          },
          i18n('forceResignation'),
        ),
        h(
          'button.button',
          {
            hook: util.bind('click', () => ctrl.socket.sendLoading('draw-force')),
          },
          i18n('forceDraw'),
        ),
      ])
    : gone
      ? h('div.suggestion', [
          h('p', i18nVdomPlural('opponentLeftCounter', gone, h('strong', `${gone}`))),
        ])
      : null;
}

export function cancelDrawOffer(ctrl: RoundController): MaybeVNode {
  return ctrl.data.player.offeringDraw
    ? h(
        'div.pending',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          h('p', i18n('drawOfferSent')),
          h(
            'button.button',
            {
              hook: util.bind('click', () => ctrl.socket.sendLoading('draw-no')),
            },
            i18n('cancel'),
          ),
        ],
      )
    : null;
}

export function cancelPauseOffer(ctrl: RoundController): MaybeVNode {
  return ctrl.data.player.offeringPause
    ? h(
        'div.pending',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          h('p', i18n('adjournmentOfferSent')),
          h(
            'button.button',
            {
              hook: util.bind('click', () => ctrl.socket.sendLoading('pause-no')),
            },
            i18n('cancel'),
          ),
        ],
      )
    : null;
}

export function answerOpponentDrawOffer(ctrl: RoundController): MaybeVNode {
  return ctrl.data.opponent.offeringDraw
    ? h(
        'div.negotiation.draw',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          declineButton(ctrl, () => ctrl.socket.sendLoading('draw-no')),
          h('p', i18n('yourOpponentOffersADraw')),
          acceptButton(ctrl, 'draw-yes', () => ctrl.socket.sendLoading('draw-yes')),
        ],
      )
    : null;
}

export function answerOpponentPauseOffer(ctrl: RoundController): MaybeVNode {
  return ctrl.data.opponent.offeringPause && !ctrl.data.player.offeringPause
    ? h(
        'div.negotiation.pause',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          declineButton(ctrl, () => ctrl.socket.sendLoading('pause-no')),
          h('p', i18n('yourOpponentOffersAnAdjournment')),
          acceptButton(ctrl, 'pause-yes', () => ctrl.socket.sendLoading('pause-yes')),
        ],
      )
    : null;
}

export function cancelTakebackProposition(ctrl: RoundController): MaybeVNode {
  return ctrl.data.player.proposingTakeback
    ? h(
        'div.pending',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          h('p', i18n('takebackPropositionSent')),
          h(
            'button.button',
            {
              hook: util.bind('click', () => ctrl.socket.sendLoading('takeback-no')),
            },
            i18n('cancel'),
          ),
        ],
      )
    : null;
}

function acceptButton(ctrl: RoundController, klass: string, action: () => void) {
  const text = i18n('accept');
  return ctrl.nvui
    ? h(
        `button.${klass}`,
        {
          hook: util.bind('click', action),
        },
        text,
      )
    : h('a.accept', {
        attrs: {
          'data-icon': icons.correct,
          title: text,
        },
        hook: util.bind('click', action),
      });
}
function declineButton(
  ctrl: RoundController,
  action: () => void,
  text: string | undefined = undefined,
) {
  text = text || i18n('decline');
  return ctrl.nvui
    ? h(
        'button',
        {
          hook: util.bind('click', action),
        },
        text,
      )
    : h('a.decline', {
        attrs: {
          'data-icon': icons.cancel,
          title: text,
        },
        hook: util.bind('click', action),
      });
}

export function answerOpponentTakebackProposition(ctrl: RoundController): MaybeVNode {
  return ctrl.data.opponent.proposingTakeback
    ? h(
        'div.negotiation.takeback',
        {
          hook: util.onInsert(ctrl.autoScroll),
        },
        [
          declineButton(ctrl, () => ctrl.socket.sendLoading('takeback-no')),
          h('p', i18n('yourOpponentProposesATakeback')),
          acceptButton(ctrl, 'takeback-yes', ctrl.takebackYes),
        ],
      )
    : null;
}

export function submitUsi(ctrl: RoundController): VNode | undefined {
  return ctrl.usiToSubmit
    ? h('div.negotiation.move-confirm', [
        declineButton(ctrl, () => ctrl.submitUsi(false), i18n('cancel')),
        h('p', i18n('confirmMove')),
        acceptButton(ctrl, 'confirm-yes', () => ctrl.submitUsi(true)),
      ])
    : undefined;
}

export function backToTournament(ctrl: RoundController): VNode | undefined {
  const d = ctrl.data;
  return d.tournament?.running
    ? h('div.follow-up', [
        h(
          'a.text.fbt.strong',
          {
            class: {
              glowing: d.tournament.format === 'arena',
            },
            attrs: {
              'data-icon': icons.play,
              href: `/tournament/${d.tournament.id}`,
            },
            hook: util.bind('click', ctrl.setRedirecting),
          },
          i18n('backToTournament'),
        ),
        d.tournament.format === 'arena'
          ? h(
              'form',
              {
                attrs: {
                  method: 'post',
                  action: `/tournament/${d.tournament.id}/withdraw`,
                },
              },
              [h('button.text.fbt.weak', util.justIcon(icons.pause), i18n('pause'))],
            )
          : undefined,
        analysisButton(ctrl),
      ])
    : undefined;
}

export function moretime(ctrl: RoundController): MaybeVNode {
  if (
    !game.moretimeable(ctrl.data) ||
    (ctrl.clock && !ctrl.clock.canReceiveTime(ctrl.data.opponent.color))
  )
    return null;
  const title = ctrl.data.clock
    ? i18nPluralSame('giveNbSeconds', ctrl.data.clock.moretime)
    : i18n('preferences:giveMoreTime');
  const hook = util.bind('click', ctrl.socket.moreTime);
  return ctrl.nvui
    ? h('button.moretime', { hook }, title)
    : h('a.moretime', { attrs: { title, 'data-icon': icons.createNew }, hook });
}

// same as playerCouldRematch in modules/game/src/main/Game.scala
function isShortCustomAiGame(d: RoundData): boolean {
  return (
    game.hasAi(d) &&
    !!d.clock &&
    d.clock.initial < 60 &&
    !!d.game.initialSfen &&
    d.game.initialSfen !== initialSfen(d.game.variant.key)
  );
}

export function followUp(ctrl: RoundController): VNode {
  const d = ctrl.data;
  const rematchable =
    !d.game.rematch &&
    (status.finished(d) || status.aborted(d)) &&
    !d.tournament &&
    !d.simul &&
    !d.game.boosted &&
    !isShortCustomAiGame(d);
  const newable = (status.finished(d) || status.aborted(d)) && d.game.source === 'lobby';
  const rematchZone = ctrl.challengeRematched
    ? [
        h(
          'div.suggestion.text',
          {
            hook: onSuggestionHook,
          },
          i18n('rematchOfferSent'),
        ),
      ]
    : rematchable || d.game.rematch
      ? rematchButtons(ctrl)
      : [];
  return h('div.follow-up', [
    ...rematchZone,
    d.tournament
      ? h(
          'a.fbt',
          {
            attrs: { href: `/tournament/${d.tournament.id}` },
          },
          i18n('viewTournament'),
        )
      : null,
    newable
      ? h(
          'a.fbt',
          {
            attrs: {
              href: `/?hook_like=${d.game.id}`,
            },
          },
          i18n('newOpponent'),
        )
      : null,
    studyButton(ctrl),
    analysisButton(ctrl),
    ctrl.openStudyModal ? studyModalWrap(ctrl) : null,
  ]);
}

export function watcherFollowUp(ctrl: RoundController): VNode | null {
  const d = ctrl.data;
  const content = [
    d.game.rematch
      ? h(
          'a.fbt.text',
          {
            attrs: {
              'data-icon': icons.view,
              href: rematchUrl(d),
            },
          },
          i18n('viewRematch'),
        )
      : null,
    d.tournament
      ? h(
          'a.fbt',
          {
            attrs: { href: `/tournament/${d.tournament.id}` },
          },
          i18n('viewTournament'),
        )
      : null,
    studyButton(ctrl),
    analysisButton(ctrl),
    ctrl.openStudyModal ? studyModalWrap(ctrl) : null,
  ];
  return content.find(x => !!x) ? h('div.follow-up', content) : null;
}

const onSuggestionHook: Hooks = util.onInsert(el =>
  window.lishogi.pubsub.emit('round.suggestion', el.textContent),
);

export function sealedUsi(ctrl: RoundController): MaybeVNode {
  if (!status.prepaused(ctrl.data)) return null;

  const myTurn = game.isPlayerTurn(ctrl.data);
  return h(
    'div.suggestion',
    {
      class: {
        glowing: myTurn,
      },
    },
    h('strong.sealed-move', myTurn ? i18n('makeASealedMove') : i18n('waitingForASealedMove')),
  );
}
