import { type Prop, prop } from 'common/common';
import { icons } from 'common/icons';
import { bind, dataIcon, type MaybeVNodes } from 'common/snabbdom';
import { i18n, i18nVdom } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { renderIndexAndMove } from '../move-view';
import { baseUrl } from '../util';
import type { StudyChapterMeta, StudyData } from './interfaces';

interface StudyShareCtrl {
  studyId: string;
  chapter: () => StudyChapterMeta;
  isPrivate(): boolean;
  currentNode: () => Tree.Node;
  onMainline: () => boolean;
  withPlyUrl: Prop<boolean>;
  withPlyEmbed: Prop<boolean>;
  cloneable: () => boolean;
  offset: () => number;
  gameId: () => string | undefined;
  redraw: () => void;
}

function fromPly(ctrl: StudyShareCtrl, prop: Prop<boolean>): VNode | null {
  if (!ctrl.onMainline()) return null;
  const renderedMove = renderIndexAndMove(ctrl.currentNode(), { offset: ctrl.offset() });
  return h('label.ply', [
    h('input', {
      attrs: { type: 'checkbox', checked: prop() },
      hook: bind(
        'change',
        e => {
          prop((e.target as HTMLInputElement).checked);
        },
        ctrl.redraw,
      ),
    }),
    h(
      'span',
      renderedMove
        ? i18nVdom('study:startAtX', h('strong', renderedMove))
        : i18n('study:startAtInitialPosition'),
    ),
  ]);
}

function field(
  id: string,
  label: string,
  value: string,
  opts: { disabled?: boolean; extra?: MaybeVNodes } = {},
): VNode {
  const inputId = `study-share-${id}`;
  return h('div.field', { key: id }, [
    h('label.field__label', { attrs: { for: inputId } }, label),
    h('div.field__value', [
      h(`input#${inputId}.autoselect`, {
        attrs: { type: 'text', readonly: true, disabled: !!opts.disabled, value },
      }),
      opts.disabled
        ? null
        : h('button.copy', {
            attrs: {
              ...dataIcon(icons.copy),
              type: 'button',
              title: i18n('study:copyToClipboard'),
              'data-rel': inputId,
            },
          }),
    ]),
    opts.extra?.some(x => x) ? h('div.field__extra', opts.extra) : null,
  ]);
}

function action(icon: string, href: string, name: string, download: boolean): VNode {
  return h('a.text', { attrs: { ...dataIcon(icon), href, download } }, name);
}

export function ctrl(
  data: StudyData,
  currentChapter: () => StudyChapterMeta,
  currentNode: () => Tree.Node,
  onMainline: () => boolean,
  redraw: () => void,
  offset: () => number,
): StudyShareCtrl {
  const withPlyUrl = prop(false);
  const withPlyEmbed = prop(false);
  return {
    studyId: data.id,
    chapter: currentChapter,
    isPrivate() {
      return data.visibility === 'private';
    },
    currentNode,
    onMainline,
    withPlyUrl,
    withPlyEmbed,
    cloneable: () => data.features.cloneable,
    redraw,
    offset,
    gameId: () => (data.chapter.gameLength ? data.chapter.setup.gameId : undefined),
  };
}

export function view(ctrl: StudyShareCtrl): VNode {
  const studyId = ctrl.studyId;
  const chapter = ctrl.chapter();
  const gameId = ctrl.gameId();
  let fullUrl = `${baseUrl()}/study/${studyId}/${chapter.id}`;
  let embedUrl = `${baseUrl()}/study/embed/${studyId}/${chapter.id}`;
  const isPrivate = ctrl.isPrivate();
  if (ctrl.onMainline()) {
    const p = ctrl.currentNode().ply;
    if (ctrl.withPlyUrl()) fullUrl += `#${p}`;
    if (ctrl.withPlyEmbed()) embedUrl += `#${p}`;
  }
  const isStandard = chapter.variant === 'standard';
  const chapterFile = `/study/${studyId}/${chapter.id}`;

  return h('div.study__share', [
    h('h2.study__share__title', i18n('study:shareAndExport')),
    h('div.study__share__fields', [
      field('study', i18n('study:studyUrl'), `${baseUrl()}/study/${studyId}`),
      field('chapter', i18n('study:currentChapterUrl'), fullUrl, {
        extra: [
          fromPly(ctrl, ctrl.withPlyUrl),
          isPrivate ? null : h('span', i18n('study:youCanPasteThisInTheForumToEmbed')),
        ],
      }),
      gameId ? field('game', i18n('study:currentGameUrl'), `${baseUrl()}/${gameId}`) : null,
      isPrivate
        ? field(
            'embed',
            i18n('study:embedInYourWebsite'),
            i18n('study:onlyPublicStudiesCanBeEmbedded'),
            { disabled: true },
          )
        : field(
            'embed',
            i18n('study:embedInYourWebsite'),
            `<iframe width="600" height="371" src="${embedUrl}" frameborder="0"></iframe>`,
            {
              extra: [
                fromPly(ctrl, ctrl.withPlyEmbed),
                h(
                  'a',
                  { attrs: { href: '/developers#embed-study', target: '_blank' } },
                  i18n('study:readMoreAboutEmbedding'),
                ),
              ],
            },
          ),
      field('sfen', 'SFEN', ctrl.currentNode().sfen),
    ]),
    h('div.study__share__actions', [
      action(icons.download, `${chapterFile}.kif`, i18n('study:chapterKif'), true),
      isStandard
        ? action(icons.download, `${chapterFile}.csa`, i18n('study:chapterCsa'), true)
        : null,
      isStandard ? action(icons.download, `${chapterFile}.gif`, 'GIF', true) : null,
      ctrl.cloneable()
        ? action(icons.study, `/study/${studyId}/clone`, i18n('study:cloneStudy'), false)
        : null,
    ]),
  ]);
}
