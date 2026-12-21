import type LobbyController from './ctrl';
import {
  type FormLines,
  type FormObject,
  type FormStore,
  makeStore,
  toFormLines,
  toFormObject,
} from './form';
import type { Hook, Seek } from './interfaces';

interface FilterData {
  form: FormLines;
  filter: FormObject;
}

interface Filtered {
  visible: Hook[];
  hidden: number;
}

interface FilteredSeeks {
  visible: Seek[];
  hidden: number;
}

export default class Filter {
  store: FormStore;
  data!: FilterData | null;
  open = false;

  constructor(
    storage: LishogiStorage,
    readonly root: LobbyController,
  ) {
    this.store = makeStore(storage);
    this.set(this.store.get());
  }

  toggle = (): void => {
    this.open = !this.open;
  };

  set = (data: FormLines | null): void => {
    this.data = data && {
      form: data,
      filter: toFormObject(data),
    };
  };

  save = (form: HTMLFormElement | null): void => {
    const lines = form && toFormLines(form);
    if (lines) this.store.set(lines);
    else this.store.remove();
    this.set(lines);
    this.root.onSetFilter();
  };

  filter = (hooks: Hook[]): Filtered => {
    if (!this.data) return { visible: hooks, hidden: 0 };
    const f = this.data.filter;
    // the guest form has no mode/anonymous rows: guests only play casual games against anons
    const isAnon = this.root.isAnon;
    const visible: Hook[] = [];
    let hidden = 0;
    hooks.forEach(hook => {
      if (hook.action === 'cancel') visible.push(hook);
      else {
        if (
          !f.variant?.includes(hook.variant) ||
          (!isAnon && f.mode?.length == 1 && f.mode[0] != (hook.ra || 0).toString()) ||
          (f.increment?.length == 1 && f.increment[0] != hook.i.toString()) ||
          (f.byoyomi?.length == 1 && f.byoyomi[0] != hook.b.toString()) ||
          (!isAnon && !hook.u && (!f.anonymous || f.anonymous.length == 0)) ||
          (!f.outsideRange && hook.action === 'unjoinable')
        ) {
          if (hook.action === 'join') hidden++;
        } else {
          visible.push(hook);
        }
      }
    });
    return {
      visible: visible,
      hidden: hidden,
    };
  };

  filterSeeks = (seeks: Seek[]): FilteredSeeks => {
    if (!this.data) return { visible: seeks, hidden: 0 };
    const f = this.data.filter;
    const isAnon = this.root.isAnon;
    const visible: Seek[] = [];
    let hidden = 0;

    seeks.forEach(seek => {
      if (seek.action === 'cancel') visible.push(seek);
      else {
        if (
          !f.variant?.includes(seek.variant) ||
          (!isAnon && f.mode?.length == 1 && f.mode[0] != (seek.mode || 0).toString()) ||
          (seek.days && !f.days?.includes(seek.days.toString())) ||
          (!f.outsideRange && seek.action === 'unjoinable')
        ) {
          if (seek.action === 'join') hidden++;
        } else visible.push(seek);
      }
    });
    return {
      visible: visible,
      hidden: hidden,
    };
  };
}
