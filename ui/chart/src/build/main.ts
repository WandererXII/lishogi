import { Chart } from 'chart.js/auto';
import ChartDataLabels from 'chartjs-plugin-datalabels';
import 'chartjs-adapter-dayjs-4/';

Chart.register(ChartDataLabels);

window.Chart = Chart;
