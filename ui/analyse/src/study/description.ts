import { icons } from 'common/icons';
import { richHTML } from 'common/rich-text';
import { bind, onInsert } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { StudyCtrl } from './interfaces';

type Save = (t: string) => void;

export class DescriptionCtrl {
  edit = false;

  constructor(
    public text: string | undefined,
    readonly doSave: Save,
    readonly redraw: () => void,
  ) {}

  save(t: string): void {
    this.text = t;
    this.doSave(t);
    this.redraw();
  }

  set(t: string | undefined): void {
    this.text = t ? t : undefined;
  }
}

function descTitle() {
  return i18n('study:pinnedChapterComment');
}

export function view(study: StudyCtrl): VNode | undefined {
  const desc = study.chapterDesc;
  const contrib = study.members.canContribute() && !study.gamebookPlay();
  if (desc.edit) return edit(desc, study.data.chapter.id);
  const isEmpty = desc.text === '-';
  if (!desc.text || (isEmpty && !contrib)) return;
  return h(`div.study-desc.chapter-desc${isEmpty ? '.empty' : ''}`, [
    contrib && !isEmpty
      ? h('div.contrib', [
          h('span', descTitle()),
          h('a', {
            attrs: {
              'data-icon': icons.pencil,
              title: i18n('edit'),
            },
            hook: bind(
              'click',
              _ => {
                desc.edit = true;
              },
              desc.redraw,
            ),
          }),
          h('a', {
            attrs: {
              'data-icon': icons.trashBin,
              title: i18n('delete'),
            },
            hook: bind('click', () => {
              if (confirm(i18n('study:deletePinnedComment'))) desc.save('');
            }),
          }),
        ])
      : null,
    isEmpty
      ? h(
          'a.text.button',
          {
            hook: bind(
              'click',
              _ => {
                desc.edit = true;
              },
              desc.redraw,
            ),
          },
          descTitle(),
        )
      : h('div.text', { hook: richHTML(desc.text) }),
  ]);
}

function edit(ctrl: DescriptionCtrl, id: string): VNode {
  return h('div.study-desc-form', [
    h('div.title', [
      descTitle(),
      h('button.button.button-empty.button-red', {
        attrs: {
          'data-icon': icons.cancel,
          title: i18n('close'),
        },
        hook: bind(
          'click',
          () => {
            ctrl.edit = false;
          },
          ctrl.redraw,
        ),
      }),
    ]),
    h('form.form3', [
      h('div.form-group', [
        h(`textarea#form-control.desc-text.${id}`, {
          attrs: { maxlength: 2500 },
          hook: onInsert<HTMLInputElement>(el => {
            el.value = ctrl.text === '-' ? '' : ctrl.text || '';
            el.oninput = () => {
              ctrl.save(el.value.trim());
            };
            el.focus();
          }),
        }),
      ]),
    ]),
  ]);
}
