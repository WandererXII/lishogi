import { loadCssPath, removeCssPath } from 'common/assets';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { type CustomBackgroundData, colors, cssVariableName } from './custom-background';
import {
  bind,
  type Close,
  header,
  type Open,
  savePref,
  updateMetaThemeColor,
  urlInput,
} from './util';

type Key = 'system' | 'dark' | 'light' | 'dark-new' | 'light-new' | 'transp' | 'custom';

export interface BackgroundCtrl {
  list: Background[];
  set(k: Key): void;
  get(): Key;
  getImage(): string;
  setImage(i: string): void;
  close: Close;
}

export interface BackgroundData {
  current: Key;
  image?: string;
  customBackground?: CustomBackgroundData;
}

interface Background {
  key: Key;
  name: string;
}

function supportsCustom(): boolean {
  return (
    typeof CSS !== 'undefined' &&
    CSS.supports('color', 'oklch(0.5 0.2 240)') &&
    CSS.supports('color', 'color-mix(in srgb, red, blue)')
  );
}

export function ctrl(
  data: BackgroundData,
  redraw: Redraw,
  open: Open,
  close: Close,
): BackgroundCtrl {
  const list: Background[] = [
    { key: 'system', name: i18n('systemBackground') },
    { key: 'dark', name: i18n('dark') },
    { key: 'light', name: i18n('light') },
    { key: 'transp', name: i18n('transparent') },
  ];
  if (document.body.dataset.user) list.push({ key: 'custom', name: i18n('custom') });
  list.push(
    { key: 'dark-new', name: `${i18n('dark')} (BETA)` },
    { key: 'light-new', name: `${i18n('light')} (BETA)` },
  );

  const announceFail = () =>
    window.lishogi.announce({ msg: 'Failed to save background preference' });

  return {
    list,
    get: () => data.current,
    set(c: Key) {
      if (c === 'custom' && !supportsCustom()) return;
      data.current = c;
      redraw();

      savePref('bg', { bg: c }).catch(announceFail);

      if (c === 'dark-new' || c === 'light-new') {
        removeCssPath('common.variables');
        loadCssPath('common.variables-new');
      } else {
        removeCssPath('common.variables-new');
        loadCssPath('common.variables');
      }

      if (c === 'transp' && !data.image) {
        this.setImage(this.getImage());
      } else if (c === 'custom') {
        loadCssPath('common.custom');
        open('customBackground');
      }

      applyBackground(data, list);
    },
    getImage: () => data.image || '//lishogi1.org/assets/images/background/nature.jpg',
    setImage(i: string) {
      data.image = i;
      savePref('bgImg', { bgImg: i }).catch(announceFail);
      applyBackground(data, list);
      redraw();
    },
    close,
  };
}

export function view(ctrl: BackgroundCtrl): VNode {
  const cur = ctrl.get();

  return h('div.sub.background', [
    header(i18n('background'), ctrl.close),
    h('div.selector.large', [
      ...ctrl.list.map(bg => {
        return h(
          'button.text',
          {
            class: { active: cur === bg.key, half: bg.key.endsWith('-new') },
            hook: bind('click', () => ctrl.set(bg.key)),
            attrs:
              bg.key === 'custom' && !supportsCustom()
                ? { disabled: true, title: 'Your browser does not support this' }
                : undefined,
          },
          bg.name,
        );
      }),
    ]),
    cur === 'transp' ? urlInput(ctrl.getImage(), ctrl.setImage, 'transp') : null,
  ]);
}

function applyBackground(data: BackgroundData, list: Background[]) {
  const key = data.current;
  document.body.dataset.theme = key;

  if (key !== 'custom')
    colors
      .map(c => cssVariableName(c))
      .forEach(cssVar => {
        document.documentElement.style.removeProperty(cssVar);
      });

  document.documentElement.classList.remove(
    ...list.map(b => b.key).filter(b => b !== 'custom'),
    'custom-dark',
    'custom-light',
  );
  const kls: string =
    key === 'custom' && data.customBackground?.light
      ? 'custom-light'
      : key === 'custom'
        ? 'custom-dark'
        : key;
  document.documentElement.classList.add(...(kls === 'transp' ? ['transp', 'dark'] : [kls]));

  if (key === 'transp') {
    document.documentElement.style.setProperty('--custom-bg-img', `url(${data.image})`);
    document.body.classList.add('custom-background-img');
  } else if (key !== 'custom' || !data.customBackground?.bgImg) {
    document.body.classList.remove('custom-background-img');
  }

  updateMetaThemeColor(
    key === 'light' || key === 'light-new' || (key === 'custom' && !!data.customBackground?.light),
    key === 'system',
  );
}
