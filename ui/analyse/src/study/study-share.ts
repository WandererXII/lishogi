import { type Prop, prop } from 'common/common';
import { icons } from 'common/icons';
import { bind } from 'common/snabbdom';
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

function fromPly(ctrl: StudyShareCtrl, prop: Prop<boolean>): VNode {
  const renderedMove = renderIndexAndMove(
    {
      variant: ctrl.chapter().variant,
      withDots: true,
      showEval: false,
      offset: ctrl.offset(),
    },
    ctrl.currentNode(),
  );
  return h(
    'div.ply-wrap',
    ctrl.onMainline()
      ? h('label.ply.inlined', [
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
          ...(renderedMove
            ? i18nVdom('study:startAtX', h('strong', renderedMove))
            : [i18n('study:startAtInitialPosition')]),
        ])
      : null,
  );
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
  return h('div.study__share', [
    h('form.form3', [
      h('div.form-group', [
        h('label.form-label', i18n('study:studyUrl')),
        h('input.form-control.autoselect', {
          attrs: {
            readonly: true,
            value: `${baseUrl()}/study/${studyId}`,
          },
        }),
      ]),
      h('div.form-group', [
        h('label.form-label', i18n('study:currentChapterUrl')),
        h('input.form-control.autoselect', {
          attrs: {
            readonly: true,
            value: fullUrl,
          },
        }),
        fromPly(ctrl, ctrl.withPlyUrl),
        !isPrivate
          ? h(
              'p.form-help.text',
              {
                attrs: { 'data-icon': icons.infoCircle },
              },
              i18n('study:youCanPasteThisInTheForumToEmbed'),
            )
          : null,
      ]),
      gameId
        ? h('div.form-group', [
            h('label.form-label', i18n('study:currentGameUrl')),
            h('input.form-control.autoselect', {
              attrs: {
                readonly: true,
                value: `${baseUrl()}/${gameId}`,
              },
            }),
          ])
        : null,
      h(
        'div.form-group',
        [
          h('label.form-label', i18n('study:embedInYourWebsite')),
          h('input.form-control.autoselect', {
            attrs: {
              readonly: true,
              disabled: isPrivate,
              value: !isPrivate
                ? `<iframe width="600" height="371" src="${embedUrl}" frameborder="0"></iframe>`
                : i18n('study:onlyPublicStudiesCanBeEmbedded'),
            },
          }),
        ].concat(
          !isPrivate
            ? [
                fromPly(ctrl, ctrl.withPlyEmbed),
                h(
                  'a.form-help.text',
                  {
                    attrs: {
                      href: '/developers#embed-study',
                      target: '_blank',
                      'data-icon': icons.infoCircle,
                    },
                  },
                  i18n('study:readMoreAboutEmbedding'),
                ),
              ]
            : [],
        ),
      ),
      h('div.form-group', [
        h('label.form-label', 'SFEN'),
        h('input.form-control.autoselect', {
          attrs: {
            readonly: true,
            value: ctrl.currentNode().sfen,
          },
        }),
      ]),
    ]),
    h('div.downloads', [
      h(
        'a.button.text',
        {
          attrs: {
            'data-icon': icons.download,
            href: `/study/${studyId}/${chapter.id}.kif`,
            download: true,
          },
        },
        i18n('study:chapterKif'),
      ),
      'standard' === chapter.variant
        ? h(
            'a.button.text',
            {
              attrs: {
                'data-icon': icons.download,
                href: `/study/${studyId}/${chapter.id}.csa`,
                download: true,
              },
            },
            i18n('study:chapterCsa'),
          )
        : null,
      'standard' === chapter.variant
        ? h(
            'a.button.text',
            {
              attrs: {
                'data-icon': icons.share,
                href: `/study/${studyId}/${chapter.id}.gif`,
                download: true,
              },
            },
            'GIF',
          )
        : null,
      ctrl.cloneable()
        ? h(
            'a.button.text',
            {
              attrs: {
                'data-icon': icons.study,
                href: `/study/${studyId}/clone`,
              },
            },
            i18n('study:cloneStudy'),
          )
        : null,
    ]),
  ]);
}
