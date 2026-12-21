import { spectrum } from 'common/assets';
import { icons } from 'common/icons';
import spinner from 'common/spinner';
import { debounce } from 'common/timings';
import { i18n } from 'i18n';
import { type Hooks, h, type VNode } from 'snabbdom';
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

export function isProMode(): boolean {
  return !!document.querySelector('main.pro-mode');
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
    'button.head.text',
    {
      attrs: { 'data-icon': icons.left },
      hook: bind('click', close),
    },
    name,
  );
}

export function urlInput(
  value: string,
  set: (url: string) => void,
  mode: 'transp' | 'custom' = 'custom',
): VNode {
  const hint = 'Use https:// or // and fewer than 350 bytes.';
  return h(mode === 'transp' ? 'div.image' : 'div.url-wrap', [
    h('p', i18n('backgroundImageUrl')),
    h('input', {
      attrs: { type: 'text', placeholder: 'https://', value },
      hook: {
        insert: vm => {
          const input = vm.elm as HTMLInputElement;
          const save = () => {
            if (input.validity.valid) set(input.value.trim());
          };
          const update = mode === 'transp' ? debounce(save, 300) : save;
          input.addEventListener('input', () => {
            const url = input.value.trim();
            // Match isValidUrl in modules/common/src/main/Form.scala.
            const valid =
              !url ||
              ((url.startsWith('https://') || url.startsWith('//')) &&
                new TextEncoder().encode(url).length < 350);
            input.setCustomValidity(valid ? '' : hint);
            update();
          });
        },
      },
    }),
    h('small.url-error', { attrs: { role: 'alert' } }, hint),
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

export function colorPicker(
  title: string,
  { color, showAlpha, id }: { color: string; showAlpha: boolean; id?: string },
  onMove: (value: { hex: string; light: boolean; container: HTMLElement }) => void,
): VNode {
  const hook: Hooks = {
    insert: vnode => {
      const picker = window.Spectrum.getInstance(vnode.elm as HTMLInputElement, {
        type: 'component',
        color,
        preferredFormat: showAlpha ? 'hex8' : 'hex',
        showAlpha,
        showPalette: false,
        showButtons: false,
        allowEmpty: false,
        move: debounce(({ detail: { color } }) => {
          onMove({
            hex: showAlpha ? color.toHex8String() : color.toHexString(),
            light: color.isLight(),
            container: picker.container,
          });
        }, 20),
      });
    },
    destroy: vnode => {
      const picker = window.Spectrum.getInstance(vnode.elm as HTMLInputElement);
      picker.hide().destroy();
    },
  };
  return h('div.color-wrap', [h('p', title), h(id ? `input#${id}` : 'input', { hook })]);
}
