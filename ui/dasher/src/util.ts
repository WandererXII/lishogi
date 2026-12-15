import { spectrum } from 'common/assets';
import { icons } from 'common/icons';
import spinner from 'common/spinner';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { Mode } from './dasher';

export type Close = () => void;
export type Open = (sub: Mode) => void;

// Each response replaces the whole session cookie, so send one preference at a time.
let pendingSave: Promise<string> | undefined;

export function savePref(name: string, formData: Record<string, string | number>): Promise<string> {
  const post = () => window.lishogi.xhr.text('POST', `/pref/${name}`, { formData });
  const save = pendingSave ? pendingSave.then(post, post) : post();
  pendingSave = save;
  const clear = () => {
    if (pendingSave === save) pendingSave = undefined;
  };
  save.then(clear, clear);
  return save;
}

export function bind(eventName: string, f: (e: Event) => void) {
  return {
    insert: (vnode: VNode): void => {
      (vnode.elm as HTMLElement).addEventListener(eventName, e => {
        e.stopPropagation();
        f(e);
      });
    },
  };
}

export function header(name: string, close: Close): VNode {
  return h(
    'a.head.text',
    {
      attrs: { 'data-icon': icons.left },
      hook: bind('click', close),
    },
    name,
  );
}

export function validateUrl(url: string | undefined): boolean {
  // modules/common/src/main/Form.scala
  return (
    !url ||
    url === '' ||
    ((url.startsWith('https://') || url.startsWith('//')) &&
      url.length >= 10 &&
      new TextEncoder().encode(url).length < 350)
  );
}

export function urlInput<K extends string>(
  key: K,
  value: string,
  set: (key: K, value: string) => void,
  title: string,
): VNode {
  return h('div.url-wrap', [
    h('p', title),
    h('input', {
      attrs: {
        type: 'text',
        placeholder: 'https://',
        value: value,
      },
      hook: {
        insert: vm =>
          $(vm.elm as HTMLInputElement).on('change keyup paste', function (this: HTMLInputElement) {
            const url = $(this).val()?.trim();
            if (validateUrl(url)) set(key, url || '');
          }),
      },
    }),
  ]);
}

export function updateMetaThemeColor(isLight: boolean, system = false): void {
  document.querySelectorAll('meta[name="theme-color"]').forEach(meta => {
    meta.remove();
  });

  const createMeta = (scheme: 'dark' | 'light', media?: string) => {
    const meta = document.createElement('meta');
    meta.name = 'theme-color';
    meta.content = scheme === 'light' ? '#dbd7d1' : '#2e2a24';
    if (media) meta.media = media;
    document.head.appendChild(meta);
  };

  if (system) {
    createMeta('light', '(prefers-color-scheme: light)');
    createMeta('dark', '(prefers-color-scheme: dark)');
  } else {
    createMeta(isLight ? 'light' : 'dark');
  }
}

export interface PickerCtrl {
  loading?: 'loading' | 'done' | 'failed';
  redraw: Redraw;
}

export function pickerLoading(ctrl: PickerCtrl): VNode {
  if (!ctrl.loading) {
    ctrl.loading = 'loading';
    spectrum().then(
      () => {
        ctrl.loading = 'done';
        ctrl.redraw();
      },
      () => {
        ctrl.loading = 'failed';
        ctrl.redraw();
      },
    );
  }
  return ctrl.loading === 'failed' ? h('p', i18n('error.unknown')) : spinner();
}
