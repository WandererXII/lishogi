import type { Sort, Tab } from './interfaces';
import { isSort } from './sort';

interface Store<A> {
  set(v: string): A;
  get(): A;
}

export interface Stores {
  tab: Store<Tab>;
  sort: Store<Sort>;
}

interface Config<A> {
  key: string;
  fix(v: string | null): A;
}

const tab: Config<Tab> = {
  key: 'lobby.tab',
  fix(t: string | null): Tab {
    if (<Tab>t) return t as Tab;
    return 'presets';
  },
};
const sort: Config<Sort> = {
  key: 'lobby.sort',
  fix(s: string | null): Sort {
    return isSort(s) ? s : 'rating';
  },
};

function makeStore<A>(conf: Config<A>, userId: string): Store<A> {
  const fullKey = `${conf.key}:${userId || '-'}`;
  return {
    set(v: string): A {
      const t: A = conf.fix(v);
      window.lishogi.storage.set(fullKey, `${t}` as string);
      return t;
    },
    get(): A {
      return conf.fix(window.lishogi.storage.get(fullKey));
    },
  };
}

export function make(userId: string): Stores {
  return {
    tab: makeStore<Tab>(tab, userId),
    sort: makeStore<Sort>(sort, userId),
  };
}
