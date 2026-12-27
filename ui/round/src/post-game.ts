import { loadLishogiScript } from 'common/assets';
import { type StoredProp, storedProp } from 'common/storage';
import * as game from 'game';
import { i18n } from 'i18n';
import type RoundController from './ctrl';
import type { AnalysisProgress } from './interfaces';
import * as xhr from './xhr';

export type Panel = 'computer-analysis' | 'move-times' | 'game-export';
export type NotationOption = 'clocks' | 'evals' | 'shiftJis';

// variants the server can analyse, same as in modules/game/src/main/Game.scala
const analysableVariants: VariantKey[] = ['standard', 'minishogi', 'kyotoshogi'];

const li = window.lishogi;

interface ChartData {
  nodes: Tree.Node[];
  data: any;
}

// charts and exports below the board, only once the game is over
export default class PostGameController {
  analysis?: AnalysisProgress['analysis'];
  requested = false;

  private readonly opened: Set<Panel> = new Set();
  private readonly storedPanel: StoredProp<Panel> = storedProp<Panel>(
    'analysis.panel',
    'game-export',
  );
  private chart?: ChartData;
  private acplChart?: ReturnType<NonNullable<typeof li.modules.chartAcpl>>;

  constructor(readonly ctrl: RoundController) {}

  enabled = (): boolean => {
    const d = this.ctrl.data;
    // the TV page moves on to the next game
    return !this.ctrl.nvui && !d.tv && game.replayable(d);
  };

  panels = (): Panel[] => {
    const d = this.ctrl.data;
    const panels: Panel[] = [];
    if (game.playedPlies(d) > 4 && analysableVariants.includes(d.game.variant.key))
      panels.push('computer-analysis');
    if (
      !game.imported(d) &&
      (d.game.moveCentis || d.game.corresMoveTimes?.filter(t => t !== null) || []).length > 2
    )
      panels.push('move-times');
    panels.push('game-export');
    return panels;
  };

  activePanel = (): Panel => {
    const stored = this.storedPanel() as Panel;
    const panel = this.panels().includes(stored) ? stored : 'game-export';
    this.opened.add(panel);
    return panel;
  };

  // charts can't be drawn in a hidden panel
  wasOpened = (panel: Panel): boolean => this.opened.has(panel);

  setPanel = (panel: Panel): void => {
    this.storedPanel(panel);
    this.ctrl.redraw();
  };

  analysed = (): boolean => !!this.analysis && !this.analysis.partial;

  requestAnalysis = (): void => {
    if (!document.body.dataset.user) {
      if (confirm(i18n('youNeedAnAccountToDoThat'))) location.href = '/signup';
      return;
    }
    if (this.requested) return;
    this.requested = true;
    this.ctrl.redraw();
    xhr.requestAnalysis(this.ctrl.data.game.id).catch((res: unknown) => {
      if (res instanceof Response && res.status === 429) {
        this.requested = false;
        this.ctrl.redraw();
        alert(i18n('study:analysisRequestDeclined'));
      } else li.reload();
    });
  };

  onAnalysisProgress = (progress: AnalysisProgress): void => {
    this.analysis = progress.analysis;
    const { nodes, data } = this.chartData();
    data.analysis = progress.analysis;
    let analysed: Tree.Node | undefined = progress.tree;
    for (const [i, node] of nodes.entries()) {
      node.eval = analysed.eval;
      node.glyphs = analysed.glyphs;
      analysed = analysed.children?.find(c => c.id === nodes[i + 1]?.id);
      if (!analysed) break;
    }
    this.acplChart?.updateData(data, nodes);
    this.ctrl.redraw();
  };

  startAcplChart = async (el: HTMLCanvasElement): Promise<void> => {
    await loadLishogiScript('chart');
    await loadLishogiScript('chart.acpl');
    const { nodes, data } = this.chartData();
    this.acplChart = li.modules.chartAcpl!(el, data, nodes, this.ctrl.node.ply);
  };

  startMoveTimesChart = async (el: HTMLCanvasElement): Promise<void> => {
    await loadLishogiScript('chart');
    await loadLishogiScript('chart.movetime');
    li.modules.chartMovetime!(el, this.chartData().data, this.ctrl.node.ply);
  };

  notationOption = (option: NotationOption): boolean => {
    const stored = li.storage.get(`game-export.notation-${option}`);
    return stored === null ? option === 'clocks' : stored === 'true';
  };

  setNotationOption = (option: NotationOption, enabled: boolean): void => {
    li.storage.set(`game-export.notation-${option}`, enabled.toString());
    this.ctrl.redraw();
  };

  // the charts keep these objects, so they are updated in place
  private chartData = (): ChartData => {
    if (!this.chart) {
      const { data, mainline, moveTimes } = this.ctrl;
      const nodes = mainline.map((node, i) => ({
        ...node,
        clock: moveTimes.clocks[i - 1]?.centis,
      }));
      this.chart = {
        nodes,
        data: {
          ...data,
          game: { ...data.game, byoEntry: this.byoEntry() },
          treeParts: nodes,
          analysis: this.analysis,
        },
      };
    }
    return this.chart;
  };

  // number of the player's move that started byoyomi
  private byoEntry = (): { sente?: number; gote?: number } => {
    const { mainline, moveTimes } = this.ctrl;
    const entry: { sente?: number; gote?: number } = {};
    mainline.slice(1).forEach(({ ply }, i) => {
      const color: Color = ply % 2 ? 'sente' : 'gote';
      const inByoyomi = !!moveTimes.clocks[i]?.periods;
      const wasInMainTime = i < 2 || moveTimes.clocks[i - 2]?.periods === 0;
      if (inByoyomi && wasInMainTime) entry[color] ??= Math.ceil(ply / 2);
    });
    return entry;
  };
}
