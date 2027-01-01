import type { ArcElement, ChartConfiguration, ChartDataset, ChartType } from 'chart.js';
import { cssVar } from 'common/styles';
import { wsOnOpen, wsSend } from 'common/ws';
import { fontClearColor, fontFamily } from '../common';

declare module 'chart.js' {
  // @ts-ignore
  interface PluginOptionsByType<_TType extends ChartType> {
    needle?: {
      value: number;
    };
  }
}

window.Chart.defaults.font = fontFamily();

const v = {
  server: -1,
  network: -1,
};

// upper bounds of the good, warn and bad bands in ms, the good ones also decide the answer
const serverBands = [100, 130, 150];
const networkBands = [500, 650, 750];

function main(): void {
  wsOnOpen(() => wsSend('moveLat', true));

  document.querySelectorAll<HTMLCanvasElement>('.meter canvas').forEach((canvas, index) => {
    const colors = [cssVar('--c-good'), cssVar('--c-warn'), cssVar('--c-bad')];
    const bands = index ? networkBands : serverBands;
    const max = bands[2];
    const valueEl = canvas.parentElement!.querySelector<HTMLElement>('.value')!;
    const dataset: ChartDataset<'doughnut'>[] = [
      {
        data: bands.map((to, i) => to - (bands[i - 1] ?? 0)),
        backgroundColor: colors,
        hoverBackgroundColor: colors,
        borderWidth: 0,
        spacing: 2,
        circumference: 180,
        rotation: 270,
      },
    ];
    const config: ChartConfiguration<'doughnut'> = {
      type: 'doughnut',
      data: {
        datasets: dataset,
      },
      options: {
        events: [],
        aspectRatio: 1.8,
        cutout: '84%',
        layout: {
          // room for the scale around the arc
          padding: { top: 20, left: 32, right: 32, bottom: 8 },
        },
        plugins: {
          legend: {
            display: false,
          },
          needle: {
            value: index ? v.network : v.server,
          },
          datalabels: {
            display: false,
          },
        },
      },
      plugins: [
        {
          id: 'needle',
          afterDatasetDraw(chart, _args, _opts) {
            const ctx = chart.ctx;
            const arc = chart.getDatasetMeta(0).data[0] as ArcElement;
            const angle = (ms: number) => Math.PI * (1 + ms / max);

            ctx.save();
            ctx.translate(arc.x, arc.y);

            ctx.font = `12px ${fontFamily().family}`;
            ctx.fillStyle = cssVar('--c-font-dim');
            ctx.textBaseline = 'middle';
            [0, ...bands].forEach(ms => {
              const x = Math.cos(angle(ms));
              const y = Math.sin(angle(ms));
              ctx.textAlign = x < 0 ? 'right' : 'left';
              ctx.fillText(`${ms}`, x * (arc.outerRadius + 6), y * (arc.outerRadius + 6));
            });

            const value = chart.options.plugins?.needle?.value ?? -1;
            if (value >= 0) {
              ctx.rotate(angle(value));
              ctx.beginPath();
              ctx.lineCap = 'round';
              ctx.lineWidth = 4;
              ctx.strokeStyle = fontClearColor();
              ctx.moveTo(arc.innerRadius - 8, 0);
              ctx.lineTo(arc.outerRadius + 2, 0);
              ctx.stroke();
            }

            ctx.restore();
          },
        },
      ],
    };
    const chart = new window.Chart(canvas, config);
    const pubsub = window.lishogi.pubsub;
    const setLat = (lat: number) => {
      if (index) v.network = lat;
      else v.server = lat;
      chart.options.plugins!.needle!.value = Math.min(max, lat);
      valueEl.textContent = lat < 0 ? '–' : `${lat}`;
      chart.update();
    };
    pubsub.on(index ? 'socket.lag' : 'socket.in.mlat', (d: number) => {
      if (d < 0) return;
      setLat(Math.round(d));
      updateAnswer();
    });
    pubsub.on('socket.close', () => {
      setLat(-1);
      showAnswer('waiting');
    });
    const updateAnswer = () => {
      if (v.server === -1 || v.network === -1) return;
      const serverOk = v.server <= serverBands[0];
      const networkOk = v.network <= networkBands[0];
      showAnswer(!serverOk ? 'yep' : networkOk ? 'nope-nope' : 'nope-yep');
    };
  });
}

const showAnswer = (cls: string) => {
  document.querySelectorAll('.lag .answer span').forEach(el => {
    el.classList.toggle('none', !el.classList.contains(cls));
  });
};

window.lishogi.ready.then(() => main());
