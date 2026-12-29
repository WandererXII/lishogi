import { type Prop, prop } from 'common/common';
import { modal } from 'common/modal';
import { bind, bindSubmit, onInsert } from 'common/snabbdom';
import spinner from 'common/spinner';
import { i18n } from 'i18n';
import { colorName } from 'shogi/color-name';
import { h, type VNode } from 'snabbdom';
import { emptyRedButton, option } from '../util';
import * as chapterForm from './chapter-new-form';
import type { StudyChapterConfig, StudyChapterMeta } from './interfaces';
import { formButton } from './util';

interface StudyChapterEditFormCtrl {
  current: Prop<StudyChapterMeta | StudyChapterConfig | null>;
  mode: Prop<string | null>;
  toggle(data: StudyChapterMeta): void;
  submit(data: any): void;
  delete(id: string): void;
  clearAnnotations(id: string): void;
  //unbindFromGame(id: string): void;
  isEditing(id: string): boolean;
  redraw: Redraw;
}

export function ctrl(
  send: Socket.Send,
  chapterConfig: (id: string) => Promise<StudyChapterConfig>,
  redraw: Redraw,
): StudyChapterEditFormCtrl {
  const current = prop<StudyChapterMeta | StudyChapterConfig | null>(null);
  const mode = prop<string | null>(null);

  function open(data: StudyChapterMeta) {
    const loading: StudyChapterMeta = {
      id: data.id,
      name: data.name,
      variant: data.variant,
    };
    const onLoad = (d: StudyChapterConfig | null) => {
      if (current() !== loading) return;
      current(d);
      redraw();
    };
    current(loading);
    mode(null);
    chapterConfig(data.id).then(onLoad, () => onLoad(null));
  }

  function isEditing(id: string) {
    const c = current();
    return c ? c.id === id : false;
  }

  return {
    toggle(data) {
      if (isEditing(data.id)) current(null);
      else open(data);
    },
    current,
    mode,
    submit(data) {
      const c = current();
      if (c) {
        data.id = c.id;
        send('editChapter', data);
        current(null);
      }
    },
    delete(id) {
      send('deleteChapter', id);
      current(null);
    },
    clearAnnotations(id) {
      send('clearAnnotations', id);
      current(null);
    },
    //unbindFromGame(id) {
    //  send('unbindFromGame', id);
    //  current(null);
    //},
    isEditing,
    redraw,
  };
}

export function view(ctrl: StudyChapterEditFormCtrl): VNode | undefined {
  const data = ctrl.current();
  return data
    ? modal({
        class: `study__modal.chapter-edit.edit-${data.id}`, // full redraw when changing chapter
        onClose() {
          ctrl.current(null);
          ctrl.redraw();
        },
        content: [
          h('h2', i18n('study:editChapter')),
          h(
            'form.form3',
            {
              hook: bindSubmit(e => {
                const o: any = {};
                'name mode orientation description'.split(' ').forEach(field => {
                  o[field] = chapterForm.fieldValue(e, field);
                });
                ctrl.submit(o);
              }, ctrl.redraw),
            },
            [
              h('div.form-body', [
                h('div.form-group', [
                  h(
                    'label.form-label',
                    {
                      attrs: { for: 'chapter-name' },
                    },
                    i18n('name'),
                  ),
                  h('input#chapter-name.form-control', {
                    attrs: {
                      minlength: 2,
                      maxlength: 80,
                    },
                    hook: onInsert<HTMLInputElement>(el => {
                      if (!el.value) {
                        el.value = data.name;
                        el.select();
                        el.focus();
                      }
                    }),
                  }),
                ]),
                ...(isLoaded(data) ? viewLoaded(ctrl, data) : [spinner()]),
              ]),
              formButton(i18n('study:saveChapter'), !isLoaded(data)),
            ],
          ),
          h('div.destructive', [
            h(
              emptyRedButton,
              {
                hook: bind(
                  'click',
                  _ => {
                    if (confirm(i18n('study:clearAllCommentsInThisChapter')))
                      ctrl.clearAnnotations(data.id);
                  },
                  ctrl.redraw,
                ),
                attrs: { type: 'button' },
              },
              i18n('study:clearAnnotations'),
            ),
            h(
              emptyRedButton,
              {
                hook: bind(
                  'click',
                  _ => {
                    if (confirm(i18n('study:deleteThisChapter'))) ctrl.delete(data.id);
                  },
                  ctrl.redraw,
                ),
                attrs: { type: 'button' },
              },
              i18n('study:deleteChapter'),
            ),
            // !ctrl.chapter().gameLength
            //  ? h(
            //      emptyRedButton,
            //      {
            //        hook: bind(
            //          'click',
            //          _ => {
            //            if (
            //              confirm(
            //                `This isn't reversible. Chapter will not longer be directly linked to the game. You will be able to change the mainline, but you can't share server analysis with the game.`
            //              )
            //            )
            //              ctrl.unbindFromGame(data.id);
            //          },
            //          ctrl.redraw
            //        ),
            //        attrs: { type: 'button' },
            //      },
            //      'Unbind from game'
            //    )
            //  : null,
          ]),
        ],
      })
    : undefined;
}

function isLoaded(data: StudyChapterMeta | StudyChapterConfig): data is StudyChapterConfig {
  return Object.prototype.hasOwnProperty.call(data, 'orientation');
}

function viewLoaded(ctrl: StudyChapterEditFormCtrl, data: StudyChapterConfig): VNode[] {
  const savedMode = chapterForm.chapterMode(data);
  const modes = chapterForm.modeChoices(data.canConceal);
  if (!modes.includes(savedMode)) modes.push(savedMode);

  return [
    h('div.form-split', [
      h('div.form-group.form-half', [
        h(
          'label.form-label',
          {
            attrs: { for: 'chapter-orientation' },
          },
          i18n('study:orientation'),
        ),
        h(
          'select#chapter-orientation.form-control',
          (['sente', 'gote'] as const).map(color =>
            option(color, data.orientation, colorName(color, false)),
          ),
        ),
      ]),
      h('div.form-group.form-half', [
        h(
          'label.form-label',
          {
            attrs: { for: 'chapter-description' },
          },
          i18n('study:pinnedChapterComment'),
        ),
        h(
          'select#chapter-description.form-control',
          [
            ['', i18n('study:noPinnedComment')],
            ['1', i18n('study:rightUnderTheBoard')],
          ].map(v => option(v[0], data.description ? '1' : '', v[1])),
        ),
      ]),
    ]),
    chapterForm.modeField(modes, ctrl.mode() ?? savedMode, ctrl.mode, ctrl.redraw),
  ];
}
