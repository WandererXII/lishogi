import { loadPieceSpriteByVariants } from 'common/assets';
import { storedProp } from 'common/storage';
import throttle from 'common/throttle';
import { wsOnOpen } from 'common/ws';
import BrowserTabs from './browser-tabs';
import Filter from './filter';
import * as hookRepo from './hook-repo';
import type {
  Game,
  Hook,
  LobbyData,
  LobbyOpts,
  Preset,
  PresetOpts,
  RatingsRecord,
  Seek,
  Sort,
  SortKey,
  Tab,
} from './interfaces';
import * as seekRepo from './seek-repo';
import SetupCtrl from './setup/ctrl';
import LobbySocket from './socket';
import { make as makeStores, type Stores } from './store';
import { isHook } from './util';
import * as xhr from './xhr';

const li = window.lishogi;

export default class LobbyController {
  data: LobbyData;
  playban: { remainingSeconds: number } | undefined;
  isAnon: boolean;
  isBot: boolean;
  socket: LobbySocket;
  stores: Stores;
  browserTabs: BrowserTabs;
  tab: Tab;
  sort: Sort;
  stepHooks: Hook[] = [];
  stepping = false;
  reloadSeeks = false;
  redirecting = false;
  joining: Hook | Seek | undefined; // offer shown in the join dialog
  filter: Filter;
  ratings: RatingsRecord | undefined;
  presetOpts: PresetOpts;
  allPresets!: Preset[];
  currentPresetId: string | undefined; // real time only
  setupCtrl: SetupCtrl;

  private joiningSince = 0;
  private flushHooksTimeout?: number;
  private alreadyWatching: string[] = [];

  constructor(
    readonly opts: LobbyOpts,
    readonly redraw: () => void,
  ) {
    this.data = opts.data;
    this.data.hooks = [];
    this.setDeadlines(this.data.nowPlaying);
    this.playban = opts.playban;
    this.isBot = opts.data.me?.isBot;
    this.isAnon = !opts.data.me;
    this.ratings = opts.data.me?.ratings;

    this.presetOpts = {
      isAnon: this.isAnon,
      isNewPlayer: !!opts.data.me?.isNewPlayer,
      aiLevel: opts.data.me?.aiLevel && Number.parseInt(opts.data.me.aiLevel),
      ratings: opts.data.me?.ratings,
      ratingDiff: storedProp('presetRatingDiff', 250),
    };
    this.filter = new Filter(li.storage.make('lobby.filter4'), this);
    this.setupCtrl = new SetupCtrl(this);
    this.initAllPresets();

    this.data.seeks.forEach(s => {
      seekRepo.init(this, s);
    });

    this.socket = new LobbySocket(opts.socketSend, this);
    this.browserTabs = new BrowserTabs(this);

    this.stores = makeStores(this.data.me ? this.data.me.username.toLowerCase() : null);
    this.tab = this.isBot ? 'now_playing' : this.stores.tab.get();
    this.sort = this.stores.sort.get();

    this.flushHooksSchedule();

    this.updatePieceThemes();
    this.startWatching();

    if (this.playban) {
      if (this.playban.remainingSeconds < 86400)
        setTimeout(li.reload, this.playban.remainingSeconds * 1000);
    } else {
      setInterval(() => {
        if (hookRepo.tabs.includes(this.tab) && !this.data.hooks.length) this.socket.realTimeIn();
      }, 15 * 1000);
    }

    window.lishogi.StrongSocket.initiated.then(() => {
      if (opts.hookLike) {
        this.setupCtrl.initData('hook');
        window.lishogi.xhr
          .json('POST', `/setup/hook/${window.lishogi.sri}/like/${opts.hookLike}`, {
            url: {
              // the server centres the range on the rating in the game's perf
              rd: `${this.setupCtrl.data.ratingMin}-${this.setupCtrl.data.ratingMax}`,
            },
          })
          .then(res => {
            if (res.hook.seek) this.setTab('seeks', false);
            else {
              this.browserTabs.hookCreated(res.hook.id);
              this.setTab('real_time', false);
            }
            this.redraw();
          })
          .catch(xhr.announceFailure);
        history.replaceState(null, '', '/');
      }
    });

    let opened = false;
    wsOnOpen(() => {
      if (hookRepo.tabs.includes(this.tab)) {
        this.data.hooks = [];
        this.socket.realTimeIn();
      }
      if (opened) {
        // the server dropped the old connection's game watches, and we may have missed events
        this.alreadyWatching = [];
        this.startWatching();
        if (this.data.me) this.refreshNowPlaying();
        if (this.tab === 'seeks') this.seeksNow();
        else if (this.tab === 'presets') this.seeksEventually();
        else this.reloadSeeks = true;
      }
      opened = true;
    });
  }

  private doFlushHooks() {
    this.stepHooks = this.data.hooks.slice(0);
    if (this.tab === 'real_time') this.redraw();
  }

  flushHooks = (now: boolean): void => {
    if (this.flushHooksTimeout) clearTimeout(this.flushHooksTimeout);
    if (now) this.doFlushHooks();
    else {
      this.stepping = true;
      if (this.tab === 'real_time') this.redraw();
      setTimeout(() => {
        this.stepping = false;
        this.doFlushHooks();
      }, 500);
    }
    this.flushHooksTimeout = this.flushHooksSchedule();
  };

  private flushHooksSchedule = (): number => setTimeout(this.flushHooks, 8000);

  initAllPresets = (): void => {
    const highestDefeatedAi = this.presetOpts.aiLevel || 1;
    const level = Math.min(Math.max(highestDefeatedAi, 2), 7); // the middle level
    this.allPresets = [
      { lim: 3, byo: 0 },
      { lim: 0, byo: 10 },
      { lim: 5, byo: 0 },
      { lim: 10, byo: 0 },
      { lim: 10, byo: 30 },
      { lim: 15, byo: 60 },
      { lim: 30, ai: level - 1 },
      { lim: 30, ai: level },
      { lim: 30, ai: level + 1 },
      { days: 3 },
      { days: 5 },
    ].map((p, i) => {
      return {
        id: `pid-${i}`,
        lim: p.lim || 0,
        byo: p.byo || 0,
        inc: 0,
        per: 1,
        ai: p.ai,
        days: p.days || 1,
        timeMode: p.days ? 2 : 1,
      };
    });
  };

  setTab = (tab: Tab, store = true, loadSeeks = true): void => {
    if (tab !== this.tab) {
      this.joining = undefined;
      if (tab === 'seeks' && loadSeeks) this.seeksNow();
      if (hookRepo.tabs.includes(tab) && !hookRepo.tabs.includes(this.tab))
        this.socket.realTimeIn();
      else if (hookRepo.tabs.includes(this.tab) && !hookRepo.tabs.includes(tab)) {
        this.socket.realTimeOut();
        this.data.hooks = [];
      }
      if (tab === 'presets' && this.reloadSeeks && loadSeeks) this.seeksEventually();
      if (store) this.tab = this.stores.tab.set(tab);
      else this.tab = tab;
    }
    this.filter.open = false;
  };

  setSort = (sort: SortKey): void => {
    if (sort === this.sort) this.sort = this.stores.sort.set(`${sort}-reverse`);
    else this.sort = this.stores.sort.set(sort);
  };

  closeFilter = (): void => {
    this.filter.open = false;
    this.redraw();
  };

  onSetFilter = (): void => {
    this.flushHooks(true);
    if (this.tab !== 'real_time') this.redraw();
  };

  clickHook = (id: string): void => {
    const hook = hookRepo.find(this, id);
    if (!hook || hook.disabled || hook.action === 'unjoinable' || this.stepping || this.redirecting)
      return;
    if (hook.action === 'cancel') {
      hook.disabled = true;
      this.redraw();
      this.browserTabs.cancel(hook);
    } else this.askJoin(hook);
  };

  clickSeek = (id: string): void => {
    const seek = seekRepo.find(this, id);
    if (!seek || seek.action === 'unjoinable' || this.redirecting) return;

    if (seek.action === 'cancel') this.socket.send('cancelSeek', seek.id);
    else this.askJoin(seek);
  };

  private askJoin(hs: Hook | Seek): void {
    this.filter.open = false;
    this.joining = hs;
    this.joiningSince = performance.now();
    this.redraw();
  }

  // the second half of a double click must neither join nor close the dialog
  private isJoinDialogSettled = (): boolean => performance.now() - this.joiningSince > 300;

  canJoin = (hs: Hook | Seek): boolean =>
    (isHook(hs) ? hookRepo.find(this, hs.id) : seekRepo.find(this, hs.id))?.action === 'join';

  confirmJoin = (): void => {
    const hs = this.joining;
    if (!hs || !this.isJoinDialogSettled() || !this.canJoin(hs) || this.redirecting) return;
    this.socket.send(isHook(hs) ? 'join' : 'joinSeek', hs.id);
    this.joining = undefined;
    this.redraw();
  };

  closeJoin = (): void => {
    if (!this.isJoinDialogSettled()) return;
    this.joining = undefined;
    this.redraw();
  };

  seeksNow: () => void = throttle(200, () =>
    setTimeout(() => xhr.seeks().then(seeks => seekRepo.setSeeks(this, seeks)), 100),
  );
  seeksEventually: () => void = throttle(7000, () =>
    setTimeout(() => xhr.seeks().then(seeks => seekRepo.setSeeks(this, seeks)), 200),
  );

  clickPreset = (preset: Preset): void => {
    const fromTab = this.tab;
    const toTab: Tab | undefined = preset.ai
      ? undefined
      : preset.timeMode === 2
        ? 'seeks'
        : 'real_time';
    xhr
      .setupFromPreset(preset, this.presetOpts)
      .then(res => {
        if (toTab === 'real_time') this.browserTabs.hookCreated(res.hook.id);
      })
      .catch(err => {
        // nothing was created: put the player back where they can try again
        if (this.currentPresetId === preset.id) this.currentPresetId = undefined;
        this.redirecting = false;
        if (this.tab === toTab) this.setTab(fromTab, false);
        xhr.announceFailure(err);
        this.redraw();
      });
    if (preset.ai) {
      this.setRedirecting();
    } else {
      if (preset.timeMode === 2) this.setTab('seeks', false, false);
      else {
        this.currentPresetId = preset.id;
        this.setTab('real_time', false);
      }
    }
  };

  gameActivity = (gameId: string): void => {
    if (this.data.nowPlaying.find(p => p.gameId === gameId)) this.refreshNowPlaying();
  };

  // one of my games ended, maybe without a move (resign, abort, timeout)
  gameFinish = (): void => {
    if (this.data.me) this.refreshNowPlaying();
  };

  refreshNowPlaying(): void {
    xhr.nowPlaying().then(res => {
      this.data.nowPlaying = this.setDeadlines(res.nowPlaying);
      if (res.nbNowPlaying !== undefined) this.data.nbNowPlaying = res.nbNowPlaying;
      this.updatePieceThemes();
      this.startWatching();
      this.redraw();
    });
  }

  // the server gives the time left when it answered; keep the deadline fixed from then on
  private setDeadlines(povs: Game[]): Game[] {
    const now = Date.now();
    povs.forEach(p => {
      if (p.secondsLeft !== undefined) p.deadline = now + p.secondsLeft * 1000;
    });
    return povs;
  }

  private updatePieceThemes() {
    loadPieceSpriteByVariants(this.data.nowPlaying.map(pov => pov.variant.key));
  }

  private startWatching() {
    const newIds = this.data.nowPlaying
      .map(p => p.gameId)
      .filter(id => !this.alreadyWatching.includes(id));
    if (newIds.length) {
      setTimeout(() => this.socket.send('startWatching', newIds.join(' ')), 2000);
      newIds.forEach(id => {
        this.alreadyWatching.push(id);
      });
    }
  }

  setRedirecting = (): void => {
    this.redirecting = true;
    this.joining = undefined;
    this.filter.open = false;
    setTimeout(() => {
      this.redirecting = false;
      this.redraw();
    }, 4000);
    this.redraw();
  };

  awake = (): void => {
    switch (this.tab) {
      case 'presets':
        this.data.hooks = [];
        this.socket.realTimeIn();
        this.seeksNow();
        break;
      case 'real_time':
        this.data.hooks = [];
        this.socket.realTimeIn();
        break;
      case 'seeks':
        this.seeksNow();
        break;
    }
    if (this.tab !== 'presets' && this.tab !== 'seeks') this.reloadSeeks = true;
  };
}
