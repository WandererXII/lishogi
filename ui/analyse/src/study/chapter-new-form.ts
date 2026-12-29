import { loadLishogiScript } from 'common/assets';
import { defined, type Prop, prop } from 'common/common';
import { modal } from 'common/modal';
import { bind, bindSubmit, onInsert } from 'common/snabbdom';
import { spinnerHtml } from 'common/spinner';
import { type StoredProp, storedProp } from 'common/storage';
import { i18n, i18nFormat } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { colorName } from 'shogi/color-name';
import { RULES } from 'shogiops/constants';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import { option } from '../util';
import type { StudyChapterConfig, StudyChapterMeta } from './interfaces';
import { importNotation } from './study-xhr';
import { formButton } from './util';

const modeNames: Record<string, string> = {
  normal: i18n('study:normalAnalysis'),
  practice: i18n('practiceWithComputer'),
  conceal: i18n('study:hideNextMoves'),
  gamebook: i18n('study:interactiveLesson'),
};

const modeInfos: Record<string, string> = {
  normal: i18n('study:normalAnalysisInfo'),
  practice: i18n('study:practiceWithComputerInfo'),
  conceal: i18n('study:hideNextMovesInfo'),
  gamebook: i18n('study:interactiveLessonInfo'),
};

export const chapterMode = (
  c: Pick<StudyChapterConfig, 'practice' | 'conceal' | 'gamebook'>,
): string =>
  c.practice ? 'practice' : defined(c.conceal) ? 'conceal' : c.gamebook ? 'gamebook' : 'normal';

// there has to be something to hide
export const modeChoices = (canConceal: boolean): string[] =>
  canConceal ? ['normal', 'conceal', 'gamebook'] : ['normal', 'gamebook'];

export const modeField = (
  choices: string[],
  mode: string,
  onChange: (mode: string) => void,
  redraw: Redraw,
): VNode =>
  h('div.form-group', { key: `mode-${choices}` }, [
    h('span#chapter-mode-label.form-label', i18n('study:analysisMode')),
    h(
      'group.radio.chapter-modes',
      {
        attrs: {
          role: 'radiogroup',
          'aria-labelledby': 'chapter-mode-label',
          'aria-describedby': 'chapter-mode-info',
        },
        hook: bind('change', e => onChange((e.target as HTMLInputElement).value), redraw),
      },
      choices.map(value =>
        h('div', [
          h(`input#chapter-mode-${value}`, {
            attrs: { type: 'radio', name: 'chapter-mode', value, checked: value === mode },
          }),
          h('label', { attrs: { for: `chapter-mode-${value}` } }, modeNames[value]),
        ]),
      ),
    ),
    h('p#chapter-mode-info.form-help', modeInfos[mode]),
  ]);

export const fieldValue = (e: Event, id: string): string =>
  (
    (e.target as HTMLElement).querySelector(
      `#chapter-${id}, [name="chapter-${id}"]:checked`,
    ) as HTMLInputElement
  )?.value;

export interface StudyChapterNewFormCtrl {
  root: AnalyseCtrl;
  vm: {
    open: boolean;
    initial: Prop<boolean>;
    tab: StoredProp<string>;
    mode: Prop<string | null>;
    editor: any;
    editorFailed: boolean;
    editorSfen: Prop<Sfen | null>;
    editorVariant: Prop<VariantKey | null>;
    editorOrientation: Prop<Color | null>;
  };
  open(): void;
  openInitial(): void;
  close(): void;
  toggle(): void;
  submit(d: any): void;
  chapters: Prop<StudyChapterMeta[]>;
  redraw: Redraw;
}

export function ctrl(
  send: Socket.Send,
  chapters: Prop<StudyChapterMeta[]>,
  root: AnalyseCtrl,
): StudyChapterNewFormCtrl {
  const vm: StudyChapterNewFormCtrl['vm'] = {
    open: false,
    initial: prop(false),
    tab: storedProp('study.form.tab', 'init'),
    mode: prop<string | null>(null),
    editor: null,
    editorFailed: false,
    editorSfen: prop<Sfen | null>(null),
    editorVariant: prop<VariantKey | null>(null),
    editorOrientation: prop<Color | null>(null),
  };

  function open() {
    vm.open = true;
    vm.initial(false);
    vm.mode(null);
  }
  function close() {
    vm.open = false;
  }

  return {
    vm,
    open,
    root,
    openInitial() {
      open();
      vm.initial(true);
    },
    close,
    toggle() {
      if (vm.open) close();
      else open();
    },
    submit(d) {
      const study = root.study!;
      d.initial = vm.initial();
      d.sticky = study.vm.mode.sticky;
      if (!d.notation) send('addChapter', d);
      else importNotation(study.data.id, d);
      close();
    },
    chapters,
    redraw: root.redraw,
  };
}

export function view(ctrl: StudyChapterNewFormCtrl): VNode {
  const activeTab = ctrl.vm.tab();
  const makeTab = (key: string, name: string, title: string) =>
    h(
      `span.${key}`,
      {
        class: { active: activeTab === key },
        attrs: { title },
        hook: bind('click', () => ctrl.vm.tab(key), ctrl.root.redraw),
      },
      name,
    );
  const currentChapter = ctrl.root.study!.data.chapter;
  const notVariantTab = activeTab === 'game' || activeTab === 'notation' || activeTab === 'edit';
  const notOrientationTab = activeTab === 'edit';
  const modes = modeChoices(activeTab === 'game' || activeTab === 'notation');
  const preferredMode = ctrl.vm.mode() ?? chapterMode(currentChapter);
  const mode = modes.includes(preferredMode) ? preferredMode : 'normal';
  let isDefaultName = true;

  return modal({
    class: 'study__modal.chapter-new',
    onClose() {
      ctrl.close();
      ctrl.redraw();
    },
    content: [
      h('h2', i18n('study:newChapter')),
      h(
        'form.form3',
        {
          hook: bindSubmit(e => {
            if (editorMissing(ctrl)) return;
            const o: any = {
              sfen:
                fieldValue(e, 'sfen') || (ctrl.vm.tab() === 'edit' ? ctrl.vm.editorSfen() : null),
              variant:
                (ctrl.vm.tab() === 'edit' && ctrl.vm.editorVariant()) || fieldValue(e, 'variant'),
              orientation:
                (ctrl.vm.tab() === 'edit' && ctrl.vm.editorOrientation()) ||
                fieldValue(e, 'orientation'),
              isDefaultName: isDefaultName,
            };
            'name game notation mode'.split(' ').forEach(field => {
              o[field] = fieldValue(e, field);
            });
            ctrl.submit(o);
          }, ctrl.redraw),
        },
        [
          h('div.tabs-horiz', [
            makeTab('init', i18n('study:empty'), i18n('study:startFromInitialPosition')),
            makeTab('edit', i18n('study:editor'), i18n('study:startFromCustomPosition')),
            makeTab('game', 'URL', i18n('study:loadAGameByUrl')),
            makeTab('sfen', 'SFEN', i18n('study:loadAPositionFromSfen')),
            makeTab('notation', 'KIF/CSA', 'KIF/CSA'),
          ]),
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
                    el.value = i18nFormat(
                      'study:chapterX',
                      ctrl.vm.initial() ? 1 : ctrl.chapters().length + 1,
                    );
                    el.onchange = () => {
                      isDefaultName = false;
                    };
                    el.select();
                    el.focus();
                  }
                }),
              }),
            ]),
            activeTab === 'edit' && ctrl.vm.editorFailed ? editorFailedView(ctrl) : null,
            activeTab === 'edit' && !ctrl.vm.editorFailed
              ? h('div.board-editor-wrap', {
                  hook: {
                    insert(vnode) {
                      const container = document.createElement('div');
                      container.innerHTML = spinnerHtml;
                      (vnode.elm as HTMLElement).appendChild(container);
                      Promise.all([
                        loadLishogiScript('editor'),
                        window.lishogi.xhr.json('GET', '/editor.json', {
                          url: {
                            sfen: ctrl.root.node.sfen,
                            variant: currentChapter.setup.variant.key,
                          },
                        }),
                      ])
                        .then(([_, data]) => {
                          // closed or switched to another tab in the meantime
                          if (!container.isConnected) return;
                          data.embed = true;
                          data.options = {
                            orientation: currentChapter.setup.orientation,
                            onChange: (sfen: string, variant: VariantKey, orientation: Color) => {
                              ctrl.vm.editorSfen(sfen);
                              ctrl.vm.editorVariant(variant);
                              ctrl.vm.editorOrientation(orientation);
                            },
                          };
                          ctrl.vm.editor = window.lishogi.modules.editor?.({
                            element: container,
                            ...data,
                          });
                          ctrl.vm.editorSfen(ctrl.vm.editor.getSfen());
                          ctrl.vm.editorVariant(ctrl.vm.editor.rules);
                          ctrl.vm.editorOrientation(ctrl.vm.editor.bottomColor());
                        })
                        .catch(err => {
                          console.error(err);
                          if (container.isConnected) ctrl.vm.editorFailed = true;
                        })
                        .then(ctrl.redraw);
                    },
                    destroy: _ => {
                      ctrl.vm.editor?.destroy();
                      ctrl.vm.editor = null;
                    },
                  },
                })
              : null,
            activeTab === 'game'
              ? h('div.form-group', [
                  h(
                    'label.form-label',
                    {
                      attrs: { for: 'chapter-game' },
                    },
                    i18nFormat('study:loadAGameFromX', 'lishogi.org'),
                  ),
                  h('textarea#chapter-game.form-control', {
                    attrs: { placeholder: i18n('study:urlOfTheGame') },
                  }),
                ])
              : null,
            activeTab === 'sfen'
              ? h('div.form-group', [
                  h('label.form-label', { attrs: { for: 'chapter-sfen' } }, 'SFEN'),
                  h('input#chapter-sfen.form-control', {
                    attrs: {
                      value: ctrl.root.node.sfen,
                      placeholder: i18n('study:loadAPositionFromSfen'),
                    },
                  }),
                ])
              : null,
            activeTab === 'notation'
              ? h('div.form-group', [
                  h('label.form-label', { attrs: { for: 'chapter-notation' } }, 'KIF/CSA'),
                  h('textarea#chapter-notation.form-control', {
                    attrs: {
                      placeholder: i18n('pasteTheKifCsaStringHere'),
                    },
                  }),
                  window.FileReader
                    ? h('input#chapter-notation-file.form-control', {
                        attrs: {
                          type: 'file',
                          accept: '.kif, .kifu, .csa',
                        },
                        hook: bind('change', e => {
                          function readFile(file: File, encoding: string) {
                            if (!file) return;
                            const reader = new FileReader();
                            reader.onload = () => {
                              const res = reader.result as string;
                              if (encoding === 'UTF-8' && res.match(/�/)) {
                                console.log(
                                  "UTF-8 didn't work, trying shift-jis, if you still have problems with your import, try converting the file to a different encoding",
                                );
                                readFile(file, 'shift-jis');
                              } else {
                                (
                                  document.getElementById('chapter-notation') as HTMLTextAreaElement
                                ).value = res;
                              }
                            };
                            reader.readAsText(file, encoding);
                          }
                          const file = (e.target as HTMLInputElement).files![0];
                          readFile(file, 'UTF-8');
                        }),
                      })
                    : null,
                ])
              : null,
            h('div.form-split', [
              h('div.form-group.form-half', [
                h(
                  'label.form-label',
                  {
                    attrs: { for: 'chapter-variant' },
                  },
                  i18n('variant'),
                ),
                h(
                  'select#chapter-variant.form-control',
                  {
                    attrs: { disabled: notVariantTab },
                  },
                  notVariantTab
                    ? [h('option', i18n('study:automatic'))]
                    : RULES.map(r => option(r, currentChapter.setup.variant.key, i18nVariant(r))),
                ),
              ]),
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
                  {
                    attrs: { disabled: notOrientationTab },
                  },
                  notOrientationTab
                    ? [h('option', i18n('study:automatic'))]
                    : (['sente', 'gote'] as const).map(color =>
                        option(color, currentChapter.setup.orientation, colorName(color, false)),
                      ),
                ),
              ]),
            ]),
            modeField(modes, mode, ctrl.vm.mode, ctrl.redraw),
          ]),
          formButton(i18n('study:createChapter'), editorMissing(ctrl)),
        ],
      ),
    ],
  });
}

// the editor tab has no position to submit while the editor is loading or failed to load
const editorMissing = (ctrl: StudyChapterNewFormCtrl): boolean =>
  ctrl.vm.tab() === 'edit' && !ctrl.vm.editor;

const editorFailedView = (ctrl: StudyChapterNewFormCtrl): VNode => {
  const reset = () => {
    ctrl.vm.editorFailed = false;
  };
  return h('div.board-editor-wrap', { key: 'failed', hook: { destroy: reset } }, [
    h('div.load-failed', [
      h('p', i18n('error.unknown')),
      h(
        'button.button',
        { attrs: { type: 'button' }, hook: bind('click', reset, ctrl.redraw) },
        i18n('retry'),
      ),
    ]),
  ]);
};
