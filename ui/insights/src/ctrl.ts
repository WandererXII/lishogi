import { customAxes, defaultFilter, filterOptions } from './filter';
import {
  type InsightData,
  type InsightFilter,
  type InsightOpts,
  type Tab,
  tabs,
  variants,
} from './types';
import { idFromVariant } from './util';

export default class InsightCtrl {
  userId: string;
  username: string;
  usernameHash: string;
  endpoint: string;
  isBot: boolean;

  errors: Partial<Record<Tab, boolean>> = {};
  private requests: Partial<Record<Tab, number>> = {};
  private lastRequest = 0;

  activeTab: Tab;
  mostPlayedMovesColor: Color;

  filterToggle = false; // mobile view

  data!: InsightData;
  filter!: InsightFilter;

  constructor(
    opts: InsightOpts,
    readonly redraw: Redraw,
  ) {
    this.username = opts.username;
    this.userId = this.username.toLowerCase();
    this.usernameHash = opts.usernameHash;
    this.endpoint = opts.endpoint;
    this.isBot = opts.isBot;

    const params = new URL(self.location.href).searchParams;
    this.processFilter(params);

    if (this.filter.color === 'gote') this.mostPlayedMovesColor = 'gote';
    else this.mostPlayedMovesColor = 'sente';

    // /insights/:username/:tab
    const tab = window.location.pathname.split('/').filter(c => c !== '')[2];
    if (tab && tabs.includes(tab as Tab)) {
      this.activeTab = tab as Tab;
    } else {
      this.activeTab = 'outcomes';
    }
    this.updateUrl();

    this.resetData();

    this.fetchData(this.activeTab);
  }

  updateUrl(): void {
    const q = this.queryString(this.activeTab, false);
    window.history.replaceState(
      '',
      '',
      `/insights/${this.userId}/${this.activeTab}${q ? `?${q}` : ''}`,
    );
  }

  changeTab(tab: Tab): void {
    this.activeTab = tab;
    this.updateUrl();
    if (!this.data[tab]) this.fetchData(tab);
  }

  processFilter(params: URLSearchParams): void {
    const df = defaultFilter(this.isBot);
    const flt: Partial<InsightFilter> = this.filter || df;

    const keys = Object.keys(flt) as (keyof InsightFilter)[];
    for (const key of keys) {
      let val: any = params.get(key);
      if (val) {
        if (key === 'variant') val = variants[(Number.parseInt(val) || 1) - 1];
        val = val || flt[key] || df[key];
        if (key !== 'custom') {
          const opt = filterOptions(key);
          if (opt.includes(val)) flt[key] = val;
        }
      }
    }

    const customType = params.get('customType') === 'moves' ? 'moves' : 'game';
    const axes = customAxes[customType];
    const xKey = params.get('xKey');
    const yKey = params.get('yKey');
    flt.custom = {
      type: customType,
      x: xKey && axes.x.includes(xKey) ? xKey : axes.x[0],
      y: yKey && axes.y.includes(yKey) ? yKey : 'nbOfMovesAndDrops',
    };

    this.filter = flt as InsightFilter;
  }

  fetchData(tab: Tab): void {
    const id = ++this.lastRequest;
    this.requests[tab] = id;
    this.errors[tab] = false;
    const queryString = this.queryString(tab, true);
    const path = `${this.endpoint}/${tab}${queryString ? `?${queryString}` : ''}`;
    fetch(path, {
      headers: {
        'Content-Type': 'application/json',
        Authorization: this.usernameHash,
      },
    })
      .then(response => {
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return response.json();
      })
      .then(data => {
        if (this.requests[tab] !== id) return;
        console.info(data);
        this.data[tab] = data;
        this.redraw();
      })
      .catch(err => {
        if (this.requests[tab] !== id) return;
        console.error(err);
        this.errors[tab] = true;
        this.redraw();
      });
  }

  queryString(tab: Tab, forApi: boolean): string {
    const params: Record<string, string> = {};
    const df = defaultFilter(this.isBot);
    if (forApi) {
      params.u = this.userId;
      params.tmz =
        window.Intl && Intl.DateTimeFormat
          ? Intl.DateTimeFormat().resolvedOptions().timeZone
          : 'UTC';
    }

    if (forApi || this.filter.since !== df.since) params.since = this.filter.since;
    if (this.filter.variant !== df.variant)
      params.variant = idFromVariant(this.filter.variant).toString();
    if (this.filter.color !== df.color) params.color = this.filter.color;
    if (this.filter.rated !== df.rated) params.rated = this.filter.rated;
    if (this.filter.computer !== df.computer) params.computer = this.filter.computer;

    if (tab === 'custom') {
      params.customType = this.filter.custom.type;
      params.xKey = this.filter.custom.x;
      params.yKey = this.filter.custom.y;
    }

    return new URLSearchParams(params).toString();
  }

  updateCustom(key: 'x' | 'y' | 'type', value: string): void {
    if (key === 'type') {
      this.filter.custom.type = value as any;
      this.filter.custom.x = customAxes[this.filter.custom.type].x[0];
      this.filter.custom.y = 'nbOfMovesAndDrops';
    } else this.filter.custom[key] = value;

    this.updateUrl();
    this.data.custom = undefined;
    this.fetchData('custom');
    this.redraw();
  }

  updateFilter(flt: Partial<InsightFilter>): void {
    if (flt.color && flt.color !== 'both') this.mostPlayedMovesColor = flt.color;

    Object.assign(this.filter, flt);
    this.updateUrl();
    this.resetData();
    this.redraw();
    this.fetchData(this.activeTab);
  }

  resetData(): void {
    this.requests = {};
    this.errors = {};
    this.data = {
      outcomes: undefined,
      moves: undefined,
      times: undefined,
      analysis: undefined,
      opponents: undefined,
      custom: undefined,
    };
  }
}
