import { defined, notNull, requestIdleCallbackWithFallback } from 'common/common';
import { icons } from 'common/icons';
import { roleToForsyth } from 'common/shogiops';
import type { MaybeVNodes } from 'common/snabbdom';
import stepwiseScroll from 'common/wheel';
import { i18n, i18nFormat } from 'i18n';
import { renderEval } from 'shogi/eval';
import { makeNotationLineWithPosition, notationsWithColor } from 'shogi/notation';
import type { Config } from 'shogiground/config';
import { usiToSquareNames } from 'shogiops/compat';
import type { Position } from 'shogiops/position/position';
import { handRoles } from 'shogiops/position/util';
import { forsythToRole, makeSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop } from 'shogiops/types';
import { makeUsi, opposite, parseUsi } from 'shogiops/util';
import { h, type VNode } from 'snabbdom';
import { modelLabel } from './nets';
import { settings } from './settings';
import type { CevalCtrl, Eval, NodeEvals } from './types';
import { unsupportedVariants } from './util';
import * as winningChances from './winning-chances';

let gaugeLast = 0;
const gaugeTicks: VNode[] = [...Array(7).keys()].map(i =>
  h(i === 3 ? 'tick.zero' : 'tick', { attrs: { style: `height: ${(i + 1) * 12.5}%` } }),
);

function localEvalInfo(ceval: CevalCtrl, evs: NodeEvals): MaybeVNodes {
  const { getNode, nextNodeBest } = ceval.opts;
  if (!evs.client) {
    if (!ceval.analysable(getNode().sfen)) return [i18n('cannotAnalysePosition')];
    if (ceval.failed() && !(evs.server && nextNodeBest())) return [i18n('engineFailedToLoad')];

    const mb = ceval.downloadProgress() / 1024 / 1024;
    return [
      evs.server && nextNodeBest()
        ? i18n('usingServerAnalysis')
        : i18n('loadingEngine') + (mb >= 1 ? ` (${mb.toFixed(1)} MiB)` : ''),
    ];
  }
  const depth = evs.client.depth || 0;
  const deeperButton = ceval.canGoDeeper()
    ? h('a.deeper', {
        attrs: {
          title: i18n('goDeeper'),
          'data-icon': icons.createNew,
        },
        hook: {
          insert: vnode =>
            (vnode.elm as HTMLElement).addEventListener('click', () => {
              ceval.goDeeper();
              ceval.redraw();
            }),
        },
      })
    : undefined;
  const t: MaybeVNodes = evs.client.cloud
    ? [
        deeperButton,
        i18nFormat('depthX', depth),
        h('span.cloud', { attrs: { title: i18n('cloudAnalysis') } }, i18n('cloud')),
      ]
    : [
        deeperButton,
        i18nFormat('depthX', `${depth}/${Math.max(depth, evs.client.maxDepth)}`),
        evs.client.knps ? `, ${Math.round(evs.client.knps)}k nodes/s` : undefined,
      ];
  return t;
}

function threatInfo(ceval: CevalCtrl, threat?: Tree.LocalEval | false): string {
  if (!threat) return ceval.failed() ? i18n('engineFailedToLoad') : i18n('loadingEngine');
  let t = i18nFormat('depthX', `${threat.depth || 0}/${threat.maxDepth}`);
  if (threat.knps) t += `, ${Math.round(threat.knps)}k nodes/s`;
  return t;
}

function threatButton({ opts }: CevalCtrl): VNode | null {
  if (opts.disableThreatMode?.()) return null;
  return h('button.show-threat', {
    class: {
      active: opts.threatMode(),
      hidden: !!opts.getNode().check,
    },
    attrs: {
      'data-icon': icons.target,
      title: `${i18n('showThreat')} (x)`,
    },
    hook: {
      insert: vnode => (vnode.elm as HTMLElement).addEventListener('click', opts.toggleThreatMode),
    },
  });
}

function engineName(ctrl: CevalCtrl): VNode {
  if (ctrl.technology !== 'none') return h('span', modelLabel(ctrl.model));
  return unsupportedVariants.includes(ctrl.variant.key)
    ? h('span', '-')
    : h('span.no-engine', i18n('noEngineSupported'));
}

// shoginet.analysis.nodes in conf/base.conf
const serverNodes = 1.25e6;

export function getBestEval(evs: NodeEvals): Eval | undefined {
  const serverEv = evs.server;
  const localEv = evs.client;

  if (!serverEv) return localEv;
  if (!localEv) return serverEv;

  // Prefer localEv if it exceeds shoginet node limit or finds a better mate.
  if (
    localEv.nodes > serverNodes ||
    (typeof localEv.mate !== 'undefined' &&
      (typeof serverEv.mate === 'undefined' || Math.abs(localEv.mate) < Math.abs(serverEv.mate)))
  )
    return localEv;

  return serverEv;
}

export function renderGauge({ opts }: CevalCtrl): VNode | undefined {
  if (opts.ongoing || !opts.showEvalGauge()) return;
  const bestEv = getBestEval(opts.currentEvals());
  let ev: number;
  if (bestEv) {
    ev = winningChances.povChances('sente', bestEv);
    gaugeLast = ev;
  } else ev = gaugeLast;

  return h(
    'div.eval-gauge',
    {
      class: {
        reverse: opts.getOrientation() === 'gote',
      },
    },
    [h('div.gote', { attrs: { style: `height: ${100 - (ev + 1) * 50}%` } }), ...gaugeTicks],
  );
}

export function renderCeval(ceval: CevalCtrl): VNode | undefined {
  const opts = ceval.opts;
  if (!ceval.allowed() || !ceval.possible || !opts.showComputer()) return;
  const enabled = ceval.enabled();
  const evs = opts.currentEvals();
  const threatMode = opts.threatMode();
  const threat = threatMode && opts.getNode().threat;
  const bestEv = threat || getBestEval(evs);
  const analysable = ceval.analysable(opts.getNode().sfen);
  const isImpasseOutcome = ceval.enteringKingRule() && opts.isImpasse();
  let pearl: VNode | string;
  let percent: number;
  if (bestEv && typeof bestEv.cp !== 'undefined') {
    pearl = renderEval(bestEv.cp);
    percent = evs.client
      ? evs.client.cloud
        ? 100
        : Math.min(100, Math.round((100 * evs.client.depth) / evs.client.maxDepth))
      : 0;
  } else if (bestEv && defined(bestEv.mate)) {
    pearl = `#${bestEv.mate}`;
    percent = 100;
  } else if (opts.outcome() || isImpasseOutcome || !analysable) {
    pearl = '-';
    percent = 0;
  } else {
    pearl = enabled && !ceval.failed() ? h('i.ddloader') : h('i');
    percent = 0;
  }
  if (threatMode) {
    if (threat) percent = Math.min(100, Math.round((100 * threat.depth) / threat.maxDepth));
    else percent = 0;
  }

  const progressBar: VNode | null = enabled
    ? h(
        'div.bar',
        h('span', {
          class: { threat: threatMode },
          attrs: { style: `width: ${percent}%` },
          hook: {
            postpatch: (old, vnode) => {
              if (old.data!.percent > percent || !!old.data!.threatMode != threatMode) {
                const el = vnode.elm as HTMLElement;
                const p = el.parentNode as HTMLElement;
                p.removeChild(el);
                p.appendChild(el);
              }
              vnode.data!.percent = percent;
              vnode.data!.threatMode = threatMode;
            },
          },
        }),
      )
    : null;

  const body: Array<VNode | null> = enabled
    ? [
        h('div.engine', [
          threatMode ? i18n('showThreat') : engineName(ceval),
          h(
            'span.info',
            opts.outcome() || isImpasseOutcome
              ? [i18n('gameOver')]
              : threatMode
                ? [threatInfo(ceval, threat)]
                : localEvalInfo(ceval, evs),
          ),
        ]),
        h('pearl', [pearl]),
      ]
    : [
        h('help', [
          engineName(ceval),
          h('span', [
            h('br'),
            analysable
              ? i18n('inLocalBrowser')
              : unsupportedVariants.includes(ceval.variant.key)
                ? i18n('variantNotSupported')
                : i18n('cannotAnalysePosition'),
          ]),
        ]),
        pearl && (analysable || bestEv) ? h('pearl', [pearl]) : null,
      ];

  const disabled = ceval.technology === 'none' || (!analysable && !enabled);
  const switchButton: VNode = h(
    'div.switch',
    {
      class: { disabled },
      attrs: {
        title: !analysable ? '' : `${i18n('toggleLocalEvaluation')} (l)`,
      },
    },
    [
      h('input#analyse-toggle-ceval.cmn-toggle.cmn-toggle--subtle', {
        attrs: {
          type: 'checkbox',
          checked: enabled,
          disabled,
        },
        hook: {
          insert: vnode => {
            const el = vnode.elm as HTMLElement;
            el.addEventListener('change', () => {
              // a focused input blocks the keyboard shortcuts
              if (!el.matches(':focus-visible')) el.blur();
              opts.toggleCeval();
            });
          },
        },
      }),
      h('label', { attrs: { for: 'analyse-toggle-ceval' } }),
    ],
  );

  return h(
    'div.ceval',
    {
      class: {
        enabled,
        computing: percent < 100 && ceval.isComputing(),
      },
    },
    [switchButton, progressBar, ...body, threatButton(ceval), ...settings(ceval)],
  );
}

function getElSfen(el: HTMLElement): string {
  return el.getAttribute('data-sfen')!;
}

function getElUsi(e: TouchEvent | MouseEvent): string | undefined {
  return (e.target as HTMLElement).closest('div.pv')?.getAttribute('data-usi') || undefined;
}

function getElUsiList(e: TouchEvent | MouseEvent): string[] {
  return getElPvMoves(e)
    .filter(notNull)
    .map(move => move.split('|')[1]);
}

function getElPvMoves(e: TouchEvent | MouseEvent): (string | null)[] {
  const pv = (e.target as HTMLElement).closest('div.pv');
  if (!pv) return [];
  return Array.from(pv.querySelectorAll(':scope > span.pv-move'), el =>
    el.getAttribute('data-board'),
  );
}

function checkHover(el: HTMLElement, ceval: CevalCtrl): void {
  requestIdleCallbackWithFallback(() => {
    ceval.setHovering(
      getElSfen(el),
      el.querySelector('div.pv:hover')?.getAttribute('data-usi') || undefined,
    );
  });
}

// the box can outlive the ceval it was created with, listeners need the latest one
type PvBox = HTMLElement & { _ceval: CevalCtrl };

export function renderPvs(ceval: CevalCtrl): VNode | undefined {
  const opts = ceval.opts;
  if (!ceval.allowed() || !ceval.possible || !opts.showComputer() || !ceval.enabled()) return;
  const multiPv = Number.parseInt(ceval.multiPv());
  const node = opts.getNode();
  let position = parseSfen(ceval.variant.key, node.sfen, false);
  let pvs: Tree.PvData[];
  let threat = false;
  let pvMoves: (string | null)[];
  let pvIndex: number | null;
  if (opts.threatMode() && node.threat) {
    pvs = node.threat.pvs;
    threat = true;
  } else if (node.ceval) pvs = node.ceval.pvs;
  else pvs = [];
  if (position.isOk) {
    if (node.usi)
      position = position.map(pos => pos.update({ lastMoveOrDrop: parseUsi(node.usi!) }));
    if (threat) {
      position = position.map(pos =>
        pos.update({
          turn: opposite(pos.turn),
          moveNumber: pos.moveNumber + 1,
        }),
      );
    }
  }
  return h(
    'div.pv_box',
    {
      attrs: { 'data-sfen': node.sfen },
      hook: {
        insert: vnode => {
          const el = vnode.elm as PvBox;
          el._ceval = ceval;
          el.addEventListener('mouseover', (e: MouseEvent) => {
            el._ceval.setHovering(getElSfen(el), getElUsi(e));
            const pvBoard = (e.target as HTMLElement).dataset.board;
            if (pvBoard) {
              pvIndex = Number((e.target as HTMLElement).dataset.moveIndex);
              pvMoves = getElPvMoves(e);
              const [sfen, usi] = pvBoard.split('|');
              el._ceval.setPvBoard({ sfen, usi });
            }
          });
          el.addEventListener(
            'wheel',
            stepwiseScroll((e: WheelEvent, scroll: boolean) => {
              e.preventDefault();
              if (pvIndex != null && pvMoves != null) {
                if (e.deltaY < 0 && pvIndex > 0 && scroll) pvIndex -= 1;
                else if (e.deltaY > 0 && pvIndex < pvMoves.length - 1 && scroll) pvIndex += 1;
                const pvBoard = pvMoves[pvIndex];
                if (pvBoard) {
                  const [sfen, usi] = pvBoard.split('|');
                  el._ceval.setPvBoard({ sfen, usi });
                }
              }
            }),
          );
          el.addEventListener('mouseout', () => el._ceval.setHovering(getElSfen(el)));
          for (const event of ['touchstart', 'mousedown'] as const) {
            el.addEventListener(event, (e: TouchEvent | MouseEvent) => {
              const usiList = getElUsiList(e);
              // touch has no hover or wheel preview, take the tapped move
              const index =
                e.type === 'touchstart'
                  ? Number((e.target as HTMLElement).dataset?.moveIndex ?? 0)
                  : (pvIndex ?? 0);
              if (usiList.length > index && !el._ceval.opts.threatMode()) {
                el._ceval.opts.playUsiList(usiList.slice(0, index + 1));
                e.preventDefault();
              }
            });
          }
          el.addEventListener('mouseleave', () => {
            el._ceval.setPvBoard(null);
            pvIndex = null;
          });
          checkHover(el, ceval);
        },
        postpatch: (_, vnode) => {
          const el = vnode.elm as PvBox;
          el._ceval = ceval;
          checkHover(el, ceval);
        },
      },
    },
    [
      ...[...Array(multiPv).keys()].map(i =>
        renderPv(threat, multiPv, pvs[i], position.isOk ? position.value : undefined),
      ),
      renderPvBoard(ceval),
    ],
  );
}

const MAX_NUM_MOVES = 16;

function renderPv(threat: boolean, multiPv: number, pv?: Tree.PvData, pos?: Position): VNode {
  const data: any = {};
  const children: VNode[] = [];
  if (pv) {
    // maybe some js move overflow detection?
    children.push(renderPvWrapToggle(pv.moves.length <= 3));
    if (!threat) {
      data.attrs = { 'data-usi': pv.moves[0] };
    }
    if (multiPv > 1) {
      children.push(h('strong', defined(pv.mate) ? `#${pv.mate}` : renderEval(pv.cp!)));
    }
    if (pos) {
      children.push(...renderPvMoves(pos, pv.moves.slice(0, MAX_NUM_MOVES)));
    }
  }
  return h('div.pv.pv--nowrap', data, children);
}

function renderPvWrapToggle(hide: boolean): VNode {
  return h('span.pv-wrap-toggle.data-icon', {
    class: {
      none: hide,
    },
    hook: {
      insert: (vnode: VNode) => {
        const el = vnode.elm as HTMLElement;
        for (const event of ['touchstart', 'mousedown']) {
          el.addEventListener(event, (e: Event) => {
            e.stopPropagation();
            e.preventDefault();
            el.closest('.pv')?.classList.toggle('pv--nowrap');
          });
        }
      },
    },
  });
}

function renderPvMoves(pos: Position, pv: Usi[]): VNode[] {
  let key = makeSfen(pos);
  const vnodes: VNode[] = [];
  const moves = pv.map(u => parseUsi(u)).filter((m): m is MoveOrDrop => defined(m));
  const notationMoves = makeNotationLineWithPosition(pos, moves, pos.lastMoveOrDrop);
  const addColorIcon = notationsWithColor();

  for (let i = 0; i < moves.length; i++) {
    const colorIcon = addColorIcon ? `.color-icon.${pos.turn}` : '';
    const moveNumber = `${pos.moveNumber}. `;
    pos = pos.play(moves[i]);
    const usi = makeUsi(moves[i]);
    const sfen = makeSfen(pos);
    key += `|${usi}`;
    vnodes.push(
      h(
        `span.pv-move${colorIcon}`,
        {
          key,
          attrs: {
            'data-move-index': i,
            'data-board': `${sfen}|${usi}`,
          },
        },
        (addColorIcon ? '' : moveNumber) + notationMoves[i],
      ),
    );
  }
  return vnodes;
}

function renderPvBoard(ceval: CevalCtrl): VNode | undefined {
  const pvBoard = ceval.pvBoard();
  if (!pvBoard) {
    return;
  }
  const { sfen, usi } = pvBoard;
  const orientation = ceval.opts.getOrientation();
  const sgConfig: Config = {
    sfen: {
      board: sfen.split(' ')[0],
      hands: sfen.split(' ')[2],
    },
    hands: {
      roles: handRoles(ceval.variant.key),
      inlined: ceval.variant.key !== 'chushogi',
    },
    forsyth: {
      fromForsyth: forsythToRole(ceval.variant.key),
      toForsyth: roleToForsyth(ceval.variant.key),
    },
    lastDests: usiToSquareNames(usi),
    orientation,
    coordinates: { enabled: false },
    viewOnly: true,
    drawable: {
      enabled: false,
      visible: false,
    },
  };
  const sgVNode = h(
    `div.mini-board.v-${ceval.variant.key}`,
    h('div.sg-wrap', {
      hook: {
        insert: (vnode: any) => {
          vnode.elm._sg = window.Shogiground(sgConfig, { board: vnode.elm });
        },
        update: (vnode: any) => vnode.elm._sg.set(sgConfig),
        destroy: (vnode: any) => vnode.elm._sg.destroy(),
      },
    }),
  );
  return h('div.pv-board', sgVNode);
}
