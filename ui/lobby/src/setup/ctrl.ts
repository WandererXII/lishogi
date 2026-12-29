import { clockEstimateSeconds } from 'common/clock';
import { debounce } from 'common/timings';
import { idToVariant, variantToId } from 'common/variant';
import { RULES } from 'shogiops/constants';
import { findHandicap, findHandicaps, isHandicap } from 'shogiops/handicaps';
import { parseSfen } from 'shogiops/sfen';
import type LobbyController from '../ctrl';
import { type FormStore, makeStore } from '../form';
import {
  aiLevelChoices,
  aiVariantChoicesTranslated,
  byoChoices,
  dayChoices,
  dayExtraChoices,
  incChoices,
  Mode,
  maxRatingChoices,
  minRatingChoices,
  modeChoices,
  Position,
  periodChoices,
  positionChoices,
  TimeMode,
  timeChoices,
  timeModeChoices,
} from './util';

const minRating = 400;
const maxRating = 4000;

export default class SetupCtrl {
  key!: SetupKey;
  data!: SetupData;

  stores: {
    hook: FormStore;
    friend: FormStore;
    ai: FormStore;
  };

  isOpen = false;
  isExtraOpen = false;
  submitted = false;
  // bumped on every open, so a late response can tell its form is gone
  private formId = 0;

  invalidSfen = false;
  error: string | undefined;

  nvui: boolean;

  constructor(public root: LobbyController) {
    this.stores = {
      hook: makeStore(window.lishogi.storage.make('lobby.setup.hook')),
      friend: makeStore(window.lishogi.storage.make('lobby.setup.friend')),
      ai: makeStore(window.lishogi.storage.make('lobby.setup.ai')),
    };
    this.nvui = root.opts.blindMode;
  }

  redraw(): void {
    this.root.redraw();
  }

  set<K extends SetupDataKey>(key: K, value: SetupData[K]): void {
    if (key === 'handicap') {
      this.data.sfen = value as string;
      this.invalidSfen = false;
      if (this.key === 'hook')
        this.data.position = value ? Position.fromPosition : Position.initial;
      this.redraw();
    } else if (key === 'sfen') {
      this.data.handicap =
        findHandicap({
          rules: this.variantKey(),
          sfen: value as SetupData['sfen'],
        })?.sfen || '';
      this.validateSfen();
    } else if (key === 'variant') {
      this.data.sfen = '';
      this.data.handicap = '';
      this.data.position = Position.initial;
      this.invalidSfen = false;
    }

    this.data[key] = value;

    if (key === 'position') this.validateSfen();

    this.updateData();

    this.redraw();
  }

  selected<K extends SetupDataKey>(key: K): SetupData[K] {
    return this.data[key];
  }

  isCorres(): boolean {
    return this.data.timeMode == TimeMode.Corres;
  }

  hasSfen(): boolean {
    return !!this.data.sfen && this.data.position === Position.fromPosition;
  }

  isHandicap(): boolean {
    return this.data.position === Position.fromPosition && this.data.sfen
      ? isHandicap({ sfen: this.data.sfen, rules: this.variantKey() })
      : false;
  }

  validateSfen: () => void = debounce(() => {
    if (this.hasSfen()) {
      const validated = parseSfen(this.variantKey(), this.data.sfen, true);
      if (validated.isOk) {
        this.invalidSfen = false;
        this.save();
        this.redraw();
      } else {
        this.invalidSfen = true;
        this.redraw();
      }
    } else if (this.invalidSfen) {
      this.invalidSfen = false;
      this.redraw();
    }
  }, 300);

  variantKey(): VariantKey {
    return idToVariant(this.data.variant);
  }

  timeSum(): number {
    return clockEstimateSeconds(
      this.data.time * 60,
      this.data.byoyomi,
      this.data.increment,
      this.data.periods,
    );
  }

  canBeRated(): boolean {
    return !(
      this.isAnon() ||
      this.hasSfen() ||
      (this.data.timeMode == TimeMode.RealTime &&
        (this.data.periods > 1 || (this.data.increment > 0 && this.data.byoyomi > 0))) ||
      (this.data.timeMode == TimeMode.RealTime && this.data.variant == 3 && this.timeSum() < 250)
    );
  }

  validTime(): boolean {
    return (
      this.data.timeMode !== TimeMode.RealTime ||
      ((this.data.time > 0 || this.data.increment > 0 || this.data.byoyomi > 0) &&
        (this.data.byoyomi > 0 || this.data.periods === 1))
    );
  }

  canChooseColor(): boolean {
    return this.key !== 'hook' || this.data.mode !== Mode.Rated;
  }

  // the giver of a lobby handicap has to be known before someone joins
  canChooseRandom(): boolean {
    return this.key !== 'hook' || !this.hasSfen();
  }

  isAnon(): boolean {
    return !document.body.dataset.user;
  }

  canSubmit(): boolean {
    const timeOk = this.validTime();
    const ratedOk = this.data.mode != Mode.Rated || this.canBeRated();
    const aiOk =
      this.key !== 'ai' ||
      this.data.timeMode !== TimeMode.RealTime ||
      this.data.variant === 1 ||
      this.data.time >= 1 ||
      this.data.byoyomi >= 10 ||
      this.data.increment >= 5;
    const sfenOk = !this.hasSfen() || !this.invalidSfen;
    const rangeOk = this.key !== 'hook' || this.validRatingRange();

    return !this.submitted && timeOk && ratedOk && aiOk && sfenOk && rangeOk;
  }

  perf(): Perf | undefined {
    if (!this.validTime()) return;
    const v = this.variantKey();
    if (v === 'standard') {
      if (this.isCorres()) return 'correspondence';
      else return 'realTime';
    } else return v;
  }

  rating(): number | undefined {
    if (!this.root.ratings) return;

    const p = this.perf();
    return p ? this.root.ratings[p]?.rating : undefined;
  }

  // clamped to the server's rating bounds (lila.rating.Glicko), which reject negative numbers
  private ratingBounds(): [number, number] | undefined {
    const rating = this.rating();
    if (rating)
      return [
        Math.max(rating - this.data.ratingMin, minRating),
        Math.min(rating + this.data.ratingMax, maxRating),
      ];
    else return;
  }

  ratingRange(): string | undefined {
    return this.ratingBounds()?.join('-');
  }

  // the server only accepts a range with distinct ordered ends
  validRatingRange(): boolean {
    const bounds = this.ratingBounds();
    return !bounds || bounds[0] < bounds[1];
  }

  initData(key: SetupKey, extraData?: Record<string, string>): void {
    this.key = key;
    this.invalidSfen = false;

    const store = this.stores[this.key]?.get() || {};

    const getNumber = (k: keyof SetupData, options: number[]): number => {
      // parseFloat: fractional minutes (0.25, 0.5, 0.75, 1.5) are valid times
      const extra = extraData?.[k] ? Number.parseFloat(extraData[k]) : undefined;
      const saved = extra ?? Number.parseFloat(store[k]);
      if (saved !== null && saved !== undefined && !isNaN(saved) && options.includes(saved))
        return saved;
      else return SetupCtrl.defaultData[k] as number;
    };

    const getString = (k: keyof SetupData, options: string[] | undefined = undefined): string => {
      const extra = extraData?.[k];
      const saved = extra ?? store[k];
      if (saved !== null && saved !== undefined && (!options || options.includes(saved)))
        return saved;
      else return SetupCtrl.defaultData[k] as string;
    };

    try {
      const variantId = getNumber(
        'variant',
        key === 'ai' ? aiVariantChoicesTranslated.map(v => v[0]) : RULES.map(r => variantToId(r)),
      );
      const timeMode = this.isAnon() ? TimeMode.RealTime : getNumber('timeMode', timeModeChoices);

      this.data = {
        variant: variantId,
        timeMode,
        time: getNumber('time', timeChoices),
        byoyomi: getNumber('byoyomi', byoChoices),
        increment: getNumber('increment', incChoices),
        periods: getNumber('periods', periodChoices),
        days: getNumber('days', key === 'hook' ? dayChoices : dayExtraChoices),
        position: getNumber('position', positionChoices),
        sfen: getString('sfen'),
        handicap: getString(
          'sfen',
          findHandicaps({ rules: idToVariant(variantId) }).map(h => h.sfen),
        ),
        level: getNumber('level', aiLevelChoices),
        ratingMin: getNumber('ratingMin', minRatingChoices),
        ratingMax: getNumber('ratingMax', maxRatingChoices),
        mode: getNumber('mode', modeChoices),
        proMode: false, // for now
        user: extraData?.user,
      };
    } catch (e) {
      console.error('Failed to parse saved form data', e);
      this.data = SetupCtrl.defaultData;
    }

    // lobby offers can only start from a known handicap
    if (key === 'hook') {
      this.data.handicap =
        (this.hasSfen() &&
          findHandicap({ rules: this.variantKey(), sfen: this.data.sfen })?.sfen) ||
        '';
      this.data.sfen = this.data.handicap;
      this.data.position = this.data.handicap ? Position.fromPosition : Position.initial;
    }

    this.updateData();

    this.validateSfen();

    this.isExtraOpen = this.data.periods > 1 || this.data.increment > 0;
  }

  updateData(): void {
    if (!this.canBeRated()) this.data.mode = Mode.Casual;
  }

  open(key: SetupKey, extraData?: Record<string, string>): void {
    this.initData(key, extraData);

    this.formId++;
    this.isOpen = true;
    this.error = undefined;
    this.submitted = false;
    this.redraw();
  }

  close(): void {
    this.save();
    this.isOpen = false;
    document.querySelectorAll('.lobby__start button.active').forEach(el => {
      el.classList.remove('active');
    });
    this.redraw();
  }

  toggleExtra(): void {
    this.isExtraOpen = !this.isExtraOpen;

    if (!this.isExtraOpen) {
      this.data.periods = 1;
      this.data.increment = 0;
    }

    this.redraw();
  }

  save = (): void => {
    this.stores[this.key].set(this.data as any);
  };

  submit = (color: Color | 'random'): void => {
    if (!this.canSubmit() || (color === 'random' && !this.canChooseRandom())) return;
    const key = this.key;
    const formId = this.formId;
    const isCurrent = () => this.isOpen && this.formId === formId;
    this.error = undefined;
    this.submitted = true;
    this.redraw();

    const isUnlimited = this.data.timeMode === TimeMode.Corres && this.data.days === 0;
    const postData = {
      variant: this.data.variant,
      timeMode: isUnlimited ? TimeMode.Unlimited : this.data.timeMode,
      time: this.data.time,
      byoyomi: this.data.byoyomi,
      increment: this.data.increment,
      periods: this.data.periods,
      days: Math.max(this.data.days, 1),
      [key === 'hook' ? 'handicap' : 'sfen']:
        this.data.position === Position.fromPosition ? this.data.sfen : '',
      level: this.data.level,
      mode: this.data.mode,
      proMode: this.data.proMode,
      ratingRange: this.ratingRange(),
      color: color,
    };

    let url = `/setup/${key}`;
    if (key === 'hook') url += `/${window.lishogi.sri}`;

    window.lishogi.xhr
      .json('POST', url, {
        url: {
          redirect: true,
          user: this.data.user && key === 'friend' ? this.data.user : undefined,
        },
        formData: postData,
      })
      .then(data => {
        if (key === 'hook') {
          if (!data.hook.seek) this.root.browserTabs.hookCreated(data.hook.id);
          this.root.setTab(postData.timeMode !== TimeMode.RealTime ? 'seeks' : 'real_time');
          if (isCurrent()) this.close();
        } else window.lishogi.redirect(data);
      })
      .catch(error => {
        if (!isCurrent()) return;
        this.submitted = false;
        try {
          const res = error as Response;
          res
            .json()
            .then((body: any) => {
              if (!isCurrent()) return;
              this.error = JSON.stringify(body.error?.global || body.error);
              this.redraw();
            })
            .catch(() => {
              console.error('Error parsing:', res);
              if (!isCurrent()) return;
              this.error = res.statusText;
              this.redraw();
            });
        } catch {
          console.error(error);
        }
      });
  };

  static defaultData: SetupData = {
    variant: variantToId('standard'),
    timeMode: TimeMode.RealTime,
    time: 30,
    byoyomi: 10,
    increment: 0,
    periods: 1,
    days: 1,
    position: Position.initial,
    handicap: '',
    sfen: '',
    level: 1,
    ratingMin: 500,
    ratingMax: 500,
    mode: Mode.Casual,
    proMode: false,
    user: undefined,
  };
}

export type SetupKey = 'hook' | 'friend' | 'ai';

interface SetupData {
  variant: number;
  timeMode: number;
  time: number;
  byoyomi: number;
  increment: number;
  periods: number;
  days: number;
  position: number;
  sfen: string;
  handicap: string;
  level: number;
  mode: number;
  proMode: boolean;
  ratingMin: number;
  ratingMax: number;
  user: string | undefined;
}

export type SetupDataKey = keyof SetupData;
