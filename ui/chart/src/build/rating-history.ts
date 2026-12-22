import type { ChartConfiguration, ChartDataset, Point, PointStyle } from 'chart.js';
import zoomPlugin from 'chartjs-plugin-zoom';
import { capitalize } from 'common/string';
import dayjs from 'dayjs';
import utc from 'dayjs/plugin/utc';
import { i18n } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { borderColor, fontClearColor, fontFamily, tooltipConfig } from '../common';
import type { PerfRatingHistory } from '../interface';

window.Chart.register(zoomPlugin);

interface Opts {
  data: PerfRatingHistory[];
  singlePerfKey?: string;
}

type TsAndRating = { ts: number; rating: number };

type ChartPerf = {
  color: string;
  borderDash: number[];
  symbol: PointStyle;
  // bc
  name: Perf | 'puzzle' | 'ultraBullet' | 'bullet' | 'blitz' | 'rapid' | 'classical';
};

type TimeButton = 'all' | '1y' | 'YTD' | '6m' | '3m' | '1m';

window.Chart.defaults.font = fontFamily();
dayjs.extend(utc);

const tinyDash = [1];
const shortDash = [3];
const noDash: number[] = [];
const longDash = [10, 5];
// order from RatingChartApi
const styles: ChartPerf[] = [
  { color: '#56b3e942', borderDash: tinyDash, symbol: 'circle', name: 'bullet' },
  { color: '#0071b269', borderDash: tinyDash, symbol: 'rectRot', name: 'blitz' },
  { color: '#009e7471', borderDash: tinyDash, symbol: 'rect', name: 'rapid' },
  { color: '#459f3b5e', borderDash: tinyDash, symbol: 'triangle', name: 'classical' },
  { color: '#009E73', borderDash: longDash, symbol: 'triangle', name: 'ultraBullet' },
  { color: '#009E73', borderDash: noDash, symbol: 'rect', name: 'realTime' },
  { color: '#F0E442', borderDash: noDash, symbol: 'rect', name: 'correspondence' },
  { color: '#E69F00', borderDash: shortDash, symbol: 'triangle', name: 'minishogi' },
  { color: '#D55E00', borderDash: shortDash, symbol: 'triangle', name: 'chushogi' },
  { color: '#CC79A7', borderDash: shortDash, symbol: 'triangle', name: 'kyotoshogi' },
  { color: '#DF5353', borderDash: shortDash, symbol: 'triangle', name: 'annanshogi' },
  { color: '#66558C', borderDash: shortDash, symbol: 'triangle', name: 'checkshogi' },
  { color: '#558c60ff', borderDash: shortDash, symbol: 'triangle', name: 'dobutsu' },
  { color: '#0072B2', borderDash: longDash, symbol: 'rect', name: 'puzzle' },
];

const oneDay = 24 * 60 * 60 * 1000;

// points are UTC midnights of the server's calendar day
const dateFormat = (d: Date) => d.toLocaleDateString(undefined, { timeZone: 'UTC' });

function main(ratingHistoryOpts: { data: string; singlePerfKey?: string }): void {
  document.querySelectorAll('.spinner').forEach(el => {
    el.remove();
  });

  const canvas = document.querySelector<HTMLCanvasElement>('canvas.rating-history');
  // the profile shows a stub instead of the chart for lame users
  if (!canvas) return;
  const data = JSON.parse(ratingHistoryOpts.data) as PerfRatingHistory[];
  const singlePerfKey = ratingHistoryOpts.singlePerfKey;

  const singlePerfIndex = data.findIndex(x => x.name === singlePerfKey);
  if (singlePerfKey && !data[singlePerfIndex]?.points.length) {
    canvas.style.display = 'none';
    return;
  }
  const allData = makeDatasets(1, { data, singlePerfKey }, singlePerfIndex);
  const startDate = allData.startDate;
  const endDate = allData.endDate;
  const threeMonthsAgo = endDate.subtract(3, 'M');
  const initial = startDate.isBefore(threeMonthsAgo) ? threeMonthsAgo : startDate;
  const config: ChartConfiguration<'line'> = {
    type: 'line',
    data: {
      datasets: allData.ds,
    },
    options: {
      interaction: {
        mode: 'nearest',
        axis: 'x',
        intersect: false,
      },
      parsing: false,
      normalized: true,
      spanGaps: true,
      maintainAspectRatio: false,
      responsive: true,
      scales: {
        x: {
          min: initial.valueOf(),
          max: endDate.valueOf(),
          type: 'time',
          display: false,
          clip: false,
          ticks: {
            source: 'data',
            maxRotation: 0,
            minRotation: 0,
            sampleSize: 0,
            autoSkip: true,
          },
        },
        y: {
          type: 'linear',
          border: {
            display: false,
          },
          grid: {
            color: borderColor(),
          },
          position: 'right',
          ticks: {
            align: 'end',
            mirror: true,
            maxTicksLimit: 7,
            format: {
              useGrouping: false,
              minimumFractionDigits: 0,
              maximumFractionDigits: 0,
            },
            minRotation: 0,
            maxRotation: 0,
            sampleSize: 0,
          },
        },
      },
      plugins: {
        zoom: {
          limits: {
            x: {
              min: startDate.valueOf(),
              max: endDate.valueOf(),
            },
          },
        },
        tooltip: {
          ...tooltipConfig,
          displayColors: true,
          usePointStyle: true,
          yAlign: 'center',
          caretPadding: 10,
          rtl: document.dir === 'rtl',
          callbacks: {
            title: (items: any) => dateFormat(dayjs.utc(items[0].parsed.x).toDate()),
          },
        },
        datalabels: {
          display: false,
        },
        legend: {
          display: false,
        },
      },
    },
  };
  const chart = new window.Chart(canvas, config);

  const buttons: { t: TimeButton; start: dayjs.Dayjs }[] = [
    { t: '1m', start: endDate.subtract(1, 'M') },
    { t: '3m', start: endDate.subtract(3, 'M') },
    { t: '6m', start: endDate.subtract(6, 'M') },
    { t: 'YTD', start: endDate.startOf('year') },
    { t: '1y', start: endDate.subtract(1, 'y') },
    { t: 'all', start: startDate },
  ];
  const timeBtn = (b: { t: TimeButton; start: dayjs.Dayjs }) =>
    `<button class = "btn-rack__btn ${initial.isSame(b.start) ? 'active' : ''}">${b.t}</button>`;
  const timeSelector = document.querySelector('.time-selector-buttons');
  if (timeSelector) {
    timeSelector.innerHTML = buttons
      .filter(b => startDate.isBefore(b.start) || b.t === 'all')
      .map(b => timeBtn(b))
      .join('');
    const btnEls = timeSelector.querySelectorAll('button');
    btnEls.forEach(btnEl => {
      btnEl.addEventListener('click', () => {
        const b = buttons.find(b => b.t === btnEl.textContent);
        if (!b) return;
        chart.zoomScale('x', { min: b.start.valueOf(), max: endDate.valueOf() });
        btnEls.forEach(el => {
          el.classList.toggle('active', el === btnEl);
        });
      });
    });
  }
  chart.zoomScale('x', { min: initial.valueOf(), max: endDate.valueOf() });
}

function makeDatasets(step: number, opts: Opts, singlePerfIndex: number) {
  const singlePerfKey = opts.singlePerfKey;
  const data = opts.data;

  const indexFilter = (_p: ChartPerf | PerfRatingHistory, i: number) =>
    !singlePerfKey || i === singlePerfIndex;
  const minMax = (d: PerfRatingHistory) => [
    getDate(d.points[0]),
    getDate(d.points[d.points.length - 1]),
  ];

  const filteredData = data.filter(indexFilter);
  const dates = filteredData
    .filter(p => p.points.length)
    .reduce((acc, p) => {
      const [min, max] = minMax(p);
      acc.push(min, max);
      return acc;
    }, [] as number[]);
  let startDate = dayjs.utc(Math.min(...dates));
  let endDate = dayjs.utc(Math.max(...dates));
  const ds: ChartDataset<'line'>[] = filteredData.map(serie => {
    const originalDatesAndRatings = serie.points.map(r => ({
      ts: getDate(r),
      rating: r[3],
    }));
    let perfStyle = styles.find(p => p.name == serie.name);
    if (!perfStyle) {
      console.warn('Perf style not found:', serie.name);
      perfStyle = styles[0];
    }

    const trans = serie.name === 'puzzle' ? i18n('puzzles') : i18nPerf(serie.name);

    const smoothData = smoothDates(originalDatesAndRatings, step, startDate.valueOf());
    return {
      indexAxis: 'x',
      type: 'line',
      label: trans || capitalize(serie.name),
      borderColor: perfStyle.color,
      hoverBorderColor: fontClearColor(),
      backgroundColor: perfStyle.color,
      pointRadius: smoothData.length === 1 ? 3 : 0,
      pointHoverRadius: 6,
      data: smoothData,
      pointStyle: perfStyle.symbol,
      borderWidth: 2,
      tension: 0,
      borderDash: perfStyle.borderDash,
      stepped: false,
      animation: false,
    };
  });
  if (endDate.diff(startDate, 'day') < 1) {
    startDate = startDate.subtract(1, 'day');
    endDate = endDate.add(1, 'day');
  }
  return { ds: ds.filter(ds => ds.data.length), startDate, endDate };
}
function smoothDates(data: TsAndRating[], step: number, begin: number) {
  const oneStep = oneDay * step;
  if (!data.length) return [];

  const end = data[data.length - 1].ts;
  const reversed = data.slice().reverse();
  const allDates: number[] = [];
  for (let i = begin; i <= end; i += oneStep) allDates.push(i);
  const result: Point[] = [];
  for (let j = 0; j < allDates.length; j++) {
    const match = reversed.find(x => x.ts <= allDates[j]);
    if (match) result.push({ x: allDates[j], y: match.rating });
  }
  return result;
}

const getDate = (p: [number, number, number, number]) => Date.UTC(p[0], p[1], p[2]);

window.lishogi.registerModule(__bundlename__, main);
