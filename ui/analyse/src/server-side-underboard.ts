import { loadLishogiScript } from 'common/assets';
import { icons } from 'common/icons';
import { modalJs } from 'common/modal';
import { ddloaderHtml } from 'common/spinner';
import { escapeHtml } from 'common/string';
import { i18n } from 'i18n';
import { engineName } from 'shogi/engine-name';
import type AnalyseCtrl from './ctrl';
import type { AnalyseData } from './interfaces';
import { baseUrl } from './util';

export default function (element: HTMLElement, ctrl: AnalyseCtrl): void {
  const li = window.lishogi;

  element.replaceWith(ctrl.opts.underboard!);
  applyNotationPreferences();

  const data = ctrl.data;
  const panels = document.querySelectorAll('.analyse__underboard__panels > div');
  const menu = document.querySelector('.analyse__underboard__menu')!;
  const tabs = Array.from(menu.querySelectorAll<HTMLElement>('[data-panel]'));
  const findTab = (panel: string) => tabs.find(tab => tab.dataset.panel === panel);

  const inputSfen = document.querySelector('.analyse__underboard__sfen') as HTMLInputElement;
  inputSfen.value = ctrl.node.sfen;

  let lastInputHash: string = ctrl.node.sfen;
  let advChart: any;
  let timeChartLoaded = false;

  if (!li.modules.analyseNvui) {
    li.pubsub.on('analysis.comp.toggle', (v: boolean) => {
      setTimeout(() => {
        selectTab(v ? findTab('computer-analysis') : tabs[1]);
      }, 50);
    });
    li.pubsub.on('analysis.change', (sfen: Sfen) => {
      const nextInputHash = sfen;
      if (sfen && nextInputHash !== lastInputHash) {
        inputSfen.value = sfen;
        lastInputHash = nextInputHash;
      }
    });
    li.pubsub.on('analysis.server.progress', (d: AnalyseData) => {
      if (!advChart) startAdvantageChart();
      else advChart.updateData(d, ctrl.mainline);
      if (d.analysis && !d.analysis.partial)
        document.getElementById('acpl-chart-container-loader')?.remove();
    });
  }

  function chartLoader() {
    const name = engineName(ctrl.data.game.variant.key, ctrl.data.game.initialSfen);
    return `<div id="acpl-chart-container-loader"><span>${name}<br>${i18n('serverAnalysis')}</span>${ddloaderHtml}</div>`;
  }
  function startAdvantageChart() {
    if (advChart || li.modules.analyseNvui) return;
    const loading = !data.analysis || !!data.analysis.partial;
    const panel = document.querySelector('.analyse__underboard__panels > .computer-analysis');
    if (!panel) return;
    if (!document.getElementById('acpl-chart-container'))
      panel.innerHTML = `<div id="acpl-chart-container"><canvas id="acpl-chart"></canvas></div>${loading ? chartLoader() : ''}`;
    else if (loading && !document.getElementById('acpl-chart-container-loader'))
      panel.insertAdjacentHTML('beforeend', chartLoader());
    loadLishogiScript('chart').then(() => {
      loadLishogiScript('chart.acpl').then(() => {
        advChart = li.modules.chartAcpl!(
          document.getElementById('acpl-chart') as HTMLCanvasElement,
          data,
          ctrl.mainline,
          ctrl.node.ply,
        );
      });
    });
  }

  const storage = li.storage.make('analysis.panel');
  const setPanel = (panel: string) => {
    tabs.forEach(tab => {
      tab.classList.toggle('active', tab.dataset.panel === panel);
    });
    panels.forEach(el => {
      el.classList.toggle('active', el.classList.contains(panel));
    });
    if (panel == 'move-times' && !timeChartLoaded)
      loadLishogiScript('chart').then(() => {
        loadLishogiScript('chart.movetime').then(() => {
          timeChartLoaded = true;
          li.modules.chartMovetime!(
            document.getElementById('movetimes-chart') as HTMLCanvasElement,
            data,
            ctrl.node.ply,
          );
        });
      });
    if (panel == 'computer-analysis' && document.getElementById('acpl-chart-container'))
      setTimeout(startAdvantageChart, 200);
  };
  const selectTab = (tab: HTMLElement | undefined) => {
    const panel = tab?.dataset.panel;
    if (!panel) return;
    storage.set(panel);
    setPanel(panel);
  };
  tabs.forEach(tab => {
    tab.addEventListener('mousedown', () => selectTab(tab));
  });
  const stored = storage.get();
  const storedTab = stored ? findTab(stored) : undefined;
  if (stored && storedTab && getComputedStyle(storedTab).display !== 'none') setPanel(stored);
  else selectTab(findTab('game-export') ?? tabs[0]);
  if (!data.analysis) {
    const form = document.querySelector<HTMLFormElement>('form.future-game-analysis');
    form?.addEventListener('submit', e => {
      e.preventDefault();
      if (form.classList.contains('must-login')) {
        if (confirm(i18n('youNeedAnAccountToDoThat'))) location.href = '/signup';
        return;
      }
      window.lishogi.xhr
        .formToXhr(form)
        .then(startAdvantageChart)
        .catch((res: Response) => {
          if (res?.status === 429) alert(i18n('study:analysisRequestDeclined'));
          else li.reload();
        });
    });
  }

  const embedHowto = document.querySelector('.analyse__underboard__panels .embed-howto');
  embedHowto?.addEventListener('click', () => {
    const url = `${baseUrl()}/embed/${data.game.id}?theme=auto&bg=auto${location.hash}`;
    const iframe = `<iframe src="${url}"\nwidth="600" height="371" frameborder="0"></iframe>`;
    modalJs({
      class: 'modal-embed',
      content: `<strong style="font-size:1.5em">${embedHowto.innerHTML}</strong>
        <br>
        <br>
        <pre>${escapeHtml(iframe)}</pre>
        <br>
        ${iframe}
        <br>
        <br>
        <a class="text" data-icon="${icons.infoCircle}" href="/developers#embed-game">
          ${i18n('study:readMoreAboutEmbedding')}
        </a>`,
    });
  });

  function updateNotationLinks(params: Record<string, boolean>): void {
    const links = document.querySelectorAll<HTMLAnchorElement>('a.game-export__notation');

    links.forEach(link => {
      const url = new URL(link.href);
      for (const [param, enabled] of Object.entries(params)) {
        url.searchParams.set(param, enabled ? '1' : '0');
      }
      link.href = url.toString();
    });
  }

  function applyNotationPreferences(): void {
    const checkboxes = document.querySelectorAll<HTMLInputElement>(
      'form.game-export__options input[type="checkbox"]',
    );
    const params: Record<string, boolean> = {};

    checkboxes.forEach(checkbox => {
      const param = checkbox.value;
      const stored = window.lishogi.storage.get(`game-export.notation-${param}`);
      const enabled = stored !== null ? stored === 'true' : param === 'clocks';

      checkbox.checked = enabled;
      params[param] = enabled;
    });

    updateNotationLinks(params);
  }

  document.querySelector('form.game-export__options')?.addEventListener('change', e => {
    const target = e.target as HTMLInputElement;
    if (target.tagName === 'INPUT' && target.type === 'checkbox') {
      const param = target.value;
      const enabled = target.checked;

      window.lishogi.storage.set(`game-export.notation-${param}`, enabled.toString());
      updateNotationLinks({ [param]: enabled });
    }
  });
}
