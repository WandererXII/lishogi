import spinner from 'common/spinner';
import { debounce } from 'common/timings';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { NoteCtrl, NoteOpts } from './interfaces';
import * as xhr from './xhr';

export function noteCtrl(opts: NoteOpts): NoteCtrl {
  let text: string | undefined = opts.text;
  let dirty = false;
  let loadFailed = false;
  let saveFailed = false;
  const save = () => {
    if (!dirty) return;
    dirty = false;
    // same limit as the server; also keeps the body within the keepalive size limit
    xhr.setNote(opts.id, (text || '').trim().slice(0, 10000)).then(
      () => {
        if (saveFailed) {
          saveFailed = false;
          opts.redraw();
        }
      },
      () => {
        dirty = true; // retried on the next edit or when the page is left
        saveFailed = true;
        opts.redraw();
      },
    );
  };
  const doPost = debounce(save, 1000);
  // don't lose the last edit when the page is left before the debounce fires
  window.addEventListener('pagehide', save);
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') save();
  });
  return {
    id: opts.id,
    text: () => text,
    loadFailed: () => loadFailed,
    saveFailed: () => saveFailed,
    fetch() {
      xhr.getNote(opts.id).then(
        t => {
          text = t || '';
          opts.redraw();
        },
        () => {
          loadFailed = true;
          opts.redraw();
        },
      );
    },
    post(t) {
      if (t === text) return;
      text = t;
      dirty = true;
      doPost();
    },
  };
}

export function noteView(ctrl: NoteCtrl): VNode[] {
  const text = ctrl.text();
  if (text == undefined)
    return ctrl.loadFailed()
      ? [h('p.note-error', i18n('error.unknown'))]
      : [
          h(
            'div.loading',
            {
              hook: {
                insert: ctrl.fetch,
              },
            },
            [spinner()],
          ),
        ];
  return [
    h('textarea', {
      key: 'note',
      attrs: {
        placeholder: i18n('typePrivateNotesHere'),
      },
      hook: {
        insert(vnode) {
          const el = vnode.elm as HTMLTextAreaElement;
          el.value = text;
          // `input` fires after the pasted/typed text is in the textarea
          for (const event of ['input', 'change'])
            el.addEventListener(event, () => ctrl.post(el.value));
        },
      },
    }),
    ...(ctrl.saveFailed() ? [h('p.note-error', { key: 'error' }, i18n('error.unknown'))] : []),
  ];
}
