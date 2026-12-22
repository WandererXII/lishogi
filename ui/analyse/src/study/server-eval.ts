import { loadLishogiScript } from 'common/assets';
import { requestIdleCallbackWithFallback } from 'common/common';
import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
import spinner, { ddloader } from 'common/spinner';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import type { AnalyseData } from '../interfaces';

export class ServerEval {
  requested = false;
  chart?: any;

  constructor(
    readonly root: AnalyseCtrl,
    readonly chapterId: () => string,
  ) {
    window.lishogi.pubsub.on('analysis.server.progress', this.updateChart);
  }

  reset = (): void => {
    this.requested = false;
  };

  request = (): void => {
    this.root.socket.send('requestAnalysis', this.chapterId());
    this.requested = true;
  };

  updateChart = (d: AnalyseData): any => this.chart?.updateData(d, this.analysedMainline());

  // the server analyses a fixed path, which may no longer be the main line
  analysedMainline = (): Tree.Node[] => {
    const path = this.root.study?.data.chapter.serverEval?.path;
    return path ? this.root.tree.getNodeList(path) : this.root.mainline;
  };
}

export function view(ctrl: ServerEval): VNode {
  const analysis = ctrl.root.data.analysis;

  if (!ctrl.root.showComputer()) return disabled();
  if (!analysis) return ctrl.requested ? requested() : requestButton(ctrl);
  const mainline = ctrl.analysedMainline();
  const chart = h(`canvas.study__server-eval.ready.${analysis.id}`, {
    hook: {
      insert: vnode => {
        const el = vnode.elm as HTMLCanvasElement;
        requestIdleCallbackWithFallback(() => {
          loadLishogiScript('chart').then(() => {
            loadLishogiScript('chart.acpl').then(() => {
              if (!el.isConnected) return;
              ctrl.chart = window.lishogi.modules.chartAcpl!(
                el,
                ctrl.root.data,
                mainline,
                ctrl.root.node.ply,
              );
            });
          });
        }, 800);
      },
      destroy: vnode => {
        if (ctrl.chart && ctrl.chart.canvas === vnode.elm) {
          ctrl.chart.destroy();
          ctrl.chart = undefined;
        }
      },
    },
  });

  const loading =
    !ctrl.root.study?.data.chapter?.serverEval?.done &&
    mainline.find(ctrl.root.partialAnalysisCallback);
  return h('div.study__server-eval.ready.', loading ? [chart, chartLoader()] : chart);
}

function disabled(): VNode {
  return h('div.study__server-eval.disabled.padded', i18n('study:analysisDisabled'));
}

function requested(): VNode {
  return h('div.study__server-eval.requested.padded', spinner());
}

function requestButton(ctrl: ServerEval) {
  const root = ctrl.root;
  return h(
    'div.study__message.study__eval-req',
    root.mainline.length < 5
      ? h('p', i18n('study:theChapterIsTooShortToBeAnalysed'))
      : !root.study!.members.canContribute()
        ? [i18n('study:onlyContributorsCanRequestAnalysis')]
        : [
            h('p', [
              i18n('study:getAFullComputerAnalysis'),
              h('br'),
              i18n('study:makeSureTheChapterIsComplete'),
            ]),
            h(
              'a.button.text',
              {
                attrs: {
                  'data-icon': icons.barChart,
                },
                hook: bind('click', ctrl.request, root.redraw),
              },
              i18n('requestAComputerAnalysis'),
            ),
          ],
  );
}

const chartLoader = (): VNode =>
  h('div#acpl-chart-container-loader', [h('span', [i18n('serverAnalysis')]), ddloader()]);
