import { renderPractice } from 'ceval/practice-view';
import * as cevalView from 'ceval/view';
import { chatMembers, makeChat } from 'chat';
import { boardControls } from 'common/board-controls';
import { defined } from 'common/common';
import { icons } from 'common/icons';
import { hasTouchEvents } from 'common/mobile';
import { getPerfIcon } from 'common/perf-icons';
import { prefs } from 'common/prefs';
import { bind, bindNonPassive, dataIcon, type MaybeVNode, onInsert } from 'common/snabbdom';
import spinner from 'common/spinner';
import stepwiseScroll from 'common/wheel';
import { playable } from 'game/game';
import * as router from 'game/router';
import { finished, playing } from 'game/status';
import { studyModal } from 'game/view/post-game-study';
import { renderResult } from 'game/view/result';
import { i18n, i18nPluralSame } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { colorName } from 'shogi/color-name';
import { impasseModal } from 'shogi/impasse-modal';
import { RULES } from 'shogiops/constants';
import { parseSfen } from 'shogiops/sfen';
import { h, type VNode } from 'snabbdom';
import { path as treePath } from 'tree';
import { render as acplView } from './acpl';
import { view as actionMenu, continueWithModal } from './action-menu';
import * as control from './control';
import type AnalyseCtrl from './ctrl';
import * as shogiground from './ground';
import type { ConcealOf } from './interfaces';
import { view as keyboardView } from './keyboard';
import { renderMoves } from './move-list';
import * as notationExport from './notation-export';
import { renderPlayerBars } from './player-bars';
import retroView from './retrospect/retro-view';
import serverSideUnderboard from './server-side-underboard';
import * as gbEdit from './study/gamebook/gamebook-edit';
import * as gbPlay from './study/gamebook/gamebook-play-view';
import type { StudyCtrl } from './study/interfaces';
import * as studyView from './study/study-view';

function renderGameResult(ctrl: AnalyseCtrl): MaybeVNode {
  const isHandicap = ctrl.isHandicap();
  const { game } = ctrl.data;
  const setup = ctrl.study?.data.chapter.setup;
  if (finished(ctrl.data))
    return renderResult({
      variant: game.variant.key,
      status: game.status,
      winner: game.winner,
      isHandicap,
    });
  else if (setup?.endStatus)
    return renderResult({
      variant: setup.variant.key,
      status: setup.endStatus.status,
      winner: setup.endStatus.winner,
      isHandicap,
    });
  return null;
}

function renderImpasse(ctrl: AnalyseCtrl): MaybeVNode {
  const { variant, initialSfen } = ctrl.data.game;
  const isHandicap = ctrl.isHandicap();
  return impasseModal({
    rules: variant.key,
    sfen: ctrl.node.sfen,
    initialSfen,
    names: { sente: colorName('sente', isHandicap), gote: colorName('gote', isHandicap) },
    onClose() {
      ctrl.impasseHelp = false;
      ctrl.redraw();
    },
  });
}

function makeConcealOf(ctrl: AnalyseCtrl): ConcealOf | undefined {
  const conceal =
    ctrl.study && ctrl.study.data.chapter.conceal !== undefined
      ? {
          owner: ctrl.study.isChapterOwner(),
          ply: ctrl.study.data.chapter.conceal,
        }
      : null;
  if (conceal)
    return (isMainline: boolean) => (path: Tree.Path, node: Tree.Node) => {
      if (!conceal || (isMainline && conceal.ply >= node.ply)) return null;
      if (treePath.contains(ctrl.path, path)) return null;
      return conceal.owner ? 'conceal' : 'hide';
    };
  return undefined;
}

function renderAnalyseMoves(ctrl: AnalyseCtrl, concealOf?: ConcealOf) {
  return h('div.analyse__moves.areplay', [renderMoves(ctrl, concealOf), renderGameResult(ctrl)]);
}

function inputs(ctrl: AnalyseCtrl): VNode | undefined {
  if (ctrl.ongoing || !ctrl.data.userAnalysis) return;
  if (ctrl.redirecting) return spinner();
  return h('div.copyables', [
    h('div.pair', [
      h('label.name', 'SFEN'),
      h('input.copyable.autoselect.analyse__underboard__sfen', {
        attrs: { spellCheck: false },
        hook: {
          insert: vnode => {
            const el = vnode.elm as HTMLInputElement;
            el.value = defined(ctrl.sfenInput) ? ctrl.sfenInput : ctrl.node.sfen;
            el.addEventListener('change', _ => {
              if (el.value !== ctrl.node.sfen && el.reportValidity())
                ctrl.changeSfen(el.value.trim());
            });
            el.addEventListener('input', _ => {
              ctrl.sfenInput = el.value;
              const position = parseSfen(ctrl.data.game.variant.key, el.value.trim(), false);
              el.setCustomValidity(position.isOk ? '' : i18n('invalidSfen'));
            });
          },
          postpatch: (_, vnode) => {
            const el = vnode.elm as HTMLInputElement;
            if (!defined(ctrl.sfenInput)) {
              el.value = ctrl.node.sfen;
              el.setCustomValidity('');
            } else if (el.value != ctrl.sfenInput) {
              el.value = ctrl.sfenInput;
            }
          },
        },
      }),
    ]),
    h('div.kif', [
      h('div.pair', [
        h('label.name', 'KIF'),
        h('textarea.copyable.autoselect', {
          attrs: { spellCheck: false },
          hook: {
            ...onInsert(el => {
              (el as HTMLTextAreaElement).value = defined(ctrl.kifInput)
                ? ctrl.kifInput
                : notationExport.renderFullKif(ctrl);
              el.addEventListener('input', e => {
                ctrl.kifInput = (e.target as HTMLTextAreaElement).value;
              });
            }),
            postpatch: (_, vnode) => {
              (vnode.elm as HTMLTextAreaElement).value = defined(ctrl.kifInput)
                ? ctrl.kifInput
                : notationExport.renderFullKif(ctrl);
            },
          },
        }),
        h(
          'button.button.button-thin.action.text',
          {
            attrs: dataIcon(icons.play),
            hook: bind(
              'click',
              _ => {
                const kif = document.querySelector<HTMLTextAreaElement>(
                  '.copyables .kif textarea',
                )!.value;
                if (kif !== notationExport.renderFullKif(ctrl)) ctrl.changeNotation(kif);
              },
              ctrl.redraw,
            ),
          },
          i18n('importKif'),
        ),
      ]),
    ]),
    ['standard'].includes(ctrl.data.game.variant.key)
      ? h('div.csa', [
          h('div.pair', [
            h('label.name', 'CSA'),
            h('textarea.copyable.autoselect', {
              attrs: { spellCheck: false },
              hook: {
                ...onInsert(el => {
                  (el as HTMLTextAreaElement).value = defined(ctrl.csaInput)
                    ? ctrl.csaInput
                    : notationExport.renderFullCsa(ctrl);
                  el.addEventListener('input', e => {
                    ctrl.csaInput = (e.target as HTMLTextAreaElement).value;
                  });
                }),
                postpatch: (_, vnode) => {
                  (vnode.elm as HTMLTextAreaElement).value = defined(ctrl.csaInput)
                    ? ctrl.csaInput
                    : notationExport.renderFullCsa(ctrl);
                },
              },
            }),
            h(
              'button.button.button-thin.action.text',
              {
                attrs: dataIcon(icons.play),
                hook: bind(
                  'click',
                  _ => {
                    const csa = document.querySelector<HTMLTextAreaElement>(
                      '.copyables .csa textarea',
                    )!.value;
                    if (csa !== notationExport.renderFullCsa(ctrl)) ctrl.changeNotation(csa);
                  },
                  ctrl.redraw,
                ),
              },
              i18n('importCsa'),
            ),
          ]),
        ])
      : null,
    h('div.url', [
      h('div.pair', [
        h('label.name', 'URL'),
        h('input.copyable.autoselect', {
          attrs: { spellCheck: false },
          hook: {
            ...onInsert(el => {
              (el as HTMLTextAreaElement).value = defined(ctrl.urlInput)
                ? ctrl.urlInput
                : notationExport.renderUrlUsiLine(ctrl);
              el.addEventListener('input', e => {
                ctrl.urlInput = (e.target as HTMLTextAreaElement).value;
              });
            }),
            postpatch: (_, vnode) => {
              (vnode.elm as HTMLTextAreaElement).value = defined(ctrl.urlInput)
                ? ctrl.urlInput
                : notationExport.renderUrlUsiLine(ctrl);
            },
          },
        }),
      ]),
      h('div.pair', [
        h('div.name'), // just for proper spacing
        h(
          'div.form-help.text',
          {
            attrs: { 'data-icon': icons.infoCircle },
          },
          [
            i18n('shareMainlineUrl'),
            ctrl.mainline.length - 1 > 300
              ? h('span.error', `MAX: ${i18nPluralSame('nbMoves', 300)}`)
              : null,
          ],
        ),
      ]),
    ]),
  ]);
}

function controls(ctrl: AnalyseCtrl) {
  return h('div.analyse__controls', [
    allControls(ctrl),
    ctrl.actionMenu.open ? actionMenu(ctrl) : null,
  ]);
}

function scrollToElement(selector: string) {
  document.querySelector(selector)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
}

function variantSelect(current: VariantKey): VNode {
  return h(
    'select.mselect__select',
    { key: current, attrs: { 'aria-label': i18n('variant'), autocomplete: 'off' } },
    RULES.map(variant =>
      h(
        'option',
        {
          attrs: {
            value: `/analysis/${variant}`,
            selected: variant === current,
            'data-icon': getPerfIcon(variant),
          },
        },
        i18nVariant(variant),
      ),
    ),
  );
}

function allControls(ctrl: AnalyseCtrl) {
  const menu = {
    act: 'menu',
    title: i18n('menu'),
    icon: icons.menu,
    expanded: ctrl.actionMenu.open,
    cls: { active: ctrl.actionMenu.open },
  };
  const canJumpPrev = ctrl.path !== '';
  const canJumpNext = !!ctrl.node.children[0];

  const canPractice = ctrl.ceval.possible && ctrl.ceval.allowed() && !ctrl.isGamebook();
  const practice = {
    title: i18n('practiceWithComputer'),
    act: 'practice',
    icon: icons.bullseye,
    cls: { active: !!ctrl.practice, disabled: !canPractice },
  };
  const study = ctrl.study;

  return boardControls({
    col1:
      ctrl.opts.mode === 'analyse'
        ? [
            {
              act: 'variant-selector',
              icon: getPerfIcon(ctrl.data.game.variant.key),
              text: i18nVariant(ctrl.data.game.variant.key),
              cls: { 'variant-selector': true, text: true },
              select: ctrl.synthetic ? variantSelect(ctrl.data.game.variant.key) : undefined,
            },
            practice,
            menu,
          ]
        : [
            study
              ? {
                  title: i18n('study:members'),
                  icon: icons.people,
                  act: 'members',
                }
              : undefined,
            ctrl.opts.chat
              ? {
                  title: i18n('chatRoom'),
                  icon: icons.talk,
                  act: 'chat',
                }
              : undefined,
            study
              ? {
                  title: i18n('study:like'),
                  icon: study.data.liked ? icons.heartFull : icons.heartOutline,
                  act: 'like',
                }
              : undefined,
            study?.members.isOwner()
              ? {
                  title: i18n('study:editStudy'),
                  icon: icons.gear,
                  act: 'settings',
                }
              : undefined,
            canPractice ? practice : undefined,
            menu,
          ],
    col2: { left: practice, right: menu },
    onClick(act) {
      if (act === 'menu') {
        ctrl.actionMenu.toggle();
        ctrl.redraw();
      } else if (act === 'practice') {
        ctrl.togglePractice();
        ctrl.redraw();
      } else if (act === 'members') {
        ctrl.study?.vm.toolTab('members');
        ctrl.redraw();
        scrollToElement('.study__members');
      } else if (act === 'chat') scrollToElement('.mchat');
      else if (act === 'like') ctrl.study?.toggleLike();
      else if (act === 'settings') {
        ctrl.study?.form.open(true);
        ctrl.redraw();
      }
    },
    jumps: {
      first: {
        click: () => {
          control.first(ctrl);
        },
        disabled: !canJumpPrev,
      },
      prev: {
        click: () => {
          control.prev(ctrl);
        },
        disabled: !canJumpPrev,
      },
      next: {
        click: () => {
          control.next(ctrl);
        },
        disabled: !canJumpNext,
      },
      last: {
        click: () => {
          control.last(ctrl);
        },
        disabled: !canJumpNext,
      },
      redraw: ctrl.redraw,
    },
  });
}

function forceInnerCoords(ctrl: AnalyseCtrl, v: boolean) {
  if (ctrl.data.pref.coords == prefs.coords.OUTSIDE) {
    document.body.classList.toggle('coords-in', v);
    document.body.classList.toggle('coords-out', !v);
  }
}

function addChapterId(study: StudyCtrl | undefined, cssClass: string) {
  return cssClass + (study?.data.chapter ? `.${study.data.chapter.id}` : '');
}

export default function (ctrl: AnalyseCtrl): VNode {
  if (ctrl.nvui) return ctrl.nvui.render(ctrl);
  const concealOf = makeConcealOf(ctrl);
  const study = ctrl.study;
  const gamebookPlay = ctrl.gamebookPlay();
  const gamebookPlayView = gamebookPlay && gbPlay.render(gamebookPlay);
  const gamebookEditView = gbEdit.running(ctrl) ? gbEdit.render(ctrl) : undefined;
  const gaugeOn = ctrl.showEvalGauge();
  const gauge = gaugeOn ? cevalView.renderGauge(ctrl.ceval) : null;
  const playerBars = renderPlayerBars(ctrl);
  const [topBar, bottomBar] = ctrl.bottomIsSente()
    ? [playerBars?.gote, playerBars?.sente]
    : [playerBars?.sente, playerBars?.gote];
  const barsInTable = !!study || (!!playerBars && ctrl.opts.mode === 'analyse');
  const barsAroundBoard = !!playerBars && !barsInTable;
  const tools =
    gamebookPlayView ||
    h(addChapterId(study, 'div.analyse__tools'), [
      cevalView.renderCeval(ctrl.ceval),
      ctrl.practice
        ? renderPractice(ctrl.practice)
        : ctrl.retro?.isSolving()
          ? null
          : cevalView.renderPvs(ctrl.ceval),
      renderAnalyseMoves(ctrl, concealOf),
      gamebookEditView,
      retroView(ctrl),
    ]);

  return h(
    `main.sb-insert.analyse.main-v-${ctrl.data.game.variant.key}.mode-${ctrl.opts.mode}`, // sb-insert - to force snabbdom to call insert
    {
      hook: {
        insert: () => {
          forceInnerCoords(ctrl, barsAroundBoard);
          if (barsAroundBoard != document.body.classList.contains('header-margin')) {
            requestAnimationFrame(() => {
              document.body.classList.toggle('header-margin', barsAroundBoard);
              ctrl.shogiground.refreshBounds();
              ctrl.redraw();
            });
          }
        },
        update(_, _2) {
          forceInnerCoords(ctrl, barsAroundBoard);
        },
        postpatch(old) {
          const classes = old.data?.class;
          if (classes?.['gauge-on'] !== gaugeOn || classes?.['has-player-bars'] !== !!playerBars)
            ctrl.shogiground.refreshBounds();
        },
      },
      class: {
        'comp-off': !ctrl.showComputer(),
        'gauge-on': gaugeOn,
        'has-player-bars': !!playerBars,
        'post-game': !!ctrl.study?.data.postGameStudy,
      },
    },
    [
      ctrl.keyboardHelp ? keyboardView(ctrl) : null,
      ctrl.studyModal()
        ? studyModal(ctrl.data.game.id, ctrl.shogiground.state.orientation, () => {
            ctrl.studyModal(false);
            ctrl.redraw();
          })
        : null,
      study ? studyView.overboard(study) : null,
      ctrl.continueWith ? continueWithModal(ctrl) : null,
      ctrl.impasseHelp ? renderImpasse(ctrl) : null,
      h(
        'div.analyse__board',
        h(
          addChapterId(
            study,
            `div.analyse__board-inner.main-board.v-${ctrl.data.game.variant.key}`,
          ),
          {
            hook:
              hasTouchEvents ||
              ctrl.gamebookPlay() ||
              window.lishogi.storage.get('scrollMoves') == '0'
                ? undefined
                : bindNonPassive(
                    'wheel',
                    stepwiseScroll((e: WheelEvent, scroll: boolean) => {
                      if (ctrl.gamebookPlay()) return;
                      const target = e.target as HTMLElement;
                      if (target.tagName !== 'SG-PIECES') return;
                      e.preventDefault();
                      if (e.deltaY > 0 && scroll) control.next(ctrl);
                      else if (e.deltaY < 0 && scroll) control.prev(ctrl);
                      ctrl.redraw();
                    }),
                  ),
          },
          [
            barsAroundBoard ? topBar : null,
            shogiground.renderBoard(ctrl),
            barsAroundBoard ? bottomBar : null,
          ],
        ),
      ),
      ...(barsInTable
        ? [
            h('div.analyse__table', [
              topBar,
              gauge,
              tools,
              study ? studyView.modes(study) : null,
              bottomBar,
            ]),
          ]
        : [gauge, tools]),
      gamebookPlayView ? null : controls(ctrl),
      h(
        'div.analyse__underboard',
        {
          hook:
            ctrl.synthetic || playable(ctrl.data)
              ? undefined
              : onInsert(elm => serverSideUnderboard(elm, ctrl)),
        },
        study ? studyView.underboard(ctrl) : [inputs(ctrl)],
      ),
      acplView(ctrl),
      h(
        'aside.analyse__side',
        {
          hook: onInsert(elm => {
            if (ctrl.opts.side) elm.replaceWith(ctrl.opts.side);
          }),
        },
        (study
          ? [studyView.side(study)]
          : [
              !ctrl.synthetic && playable(ctrl.data)
                ? h(
                    'div.back-to-game',
                    h(
                      'a.button.button-empty.text',
                      {
                        attrs: {
                          href: router.game(ctrl.data, ctrl.data.player.color),
                          'data-icon': icons.back,
                        },
                      },
                      i18n('backToGame'),
                    ),
                  )
                : null,
            ]
        ).concat(
          ctrl.opts.meta
            ? h('div.meta', {
                hook: onInsert(el => {
                  el.replaceWith(ctrl.opts.meta!);
                }),
              })
            : null,
          ctrl.opts.streamers
            ? h('div.context-streamers', {
                hook: onInsert(el => {
                  const streamers = ctrl.opts.streamers!;
                  streamers.classList.remove('none');
                  el.replaceWith(streamers);
                }),
              })
            : null,
          ctrl.opts.buttons
            ? h('section.game__buttons', {
                hook: onInsert(el => {
                  el.replaceWith(ctrl.opts.buttons!);
                }),
              })
            : null,
          ctrl.opts.chat
            ? h('section.mchat', {
                hook: onInsert(_ => {
                  if (ctrl.opts.chat.instance) ctrl.opts.chat.instance.destroy();
                  ctrl.opts.chat.parseMoves = true;
                  const live = playing(ctrl.data);
                  ctrl.opts.chat.playerFilter = live && !ctrl.data.player.spectator;
                  ctrl.opts.chat.spectatorNote = live && !!ctrl.data.player.spectator;

                  const data = ctrl.opts.data;
                  const sentePlayer = data.player.color === 'sente' ? data.player : data.opponent;
                  const gotePlayer = data.player.color === 'gote' ? data.player : data.opponent;
                  ctrl.opts.chat.players = {
                    sente: sentePlayer.user?.id,
                    gote: gotePlayer.user?.id,
                  };
                  ctrl.opts.chat.instance = makeChat(ctrl.opts.chat);
                }),
              })
            : null,
        ),
      ),
      chatMembers(),
    ],
  );
}
