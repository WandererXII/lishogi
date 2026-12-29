import { svgSprite } from 'common/icon-selector';
import { icons } from 'common/icons';
import { allLangs } from 'common/langs';
import { bind, dataIcon, type MaybeVNode, type MaybeVNodes } from 'common/snabbdom';
import { i18n, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import { iconTag } from '../util';
import { view as chapterEditFormView } from './chapter-edit-form';
import { view as chapterNewFormView } from './chapter-new-form';
import * as commentForm from './comment-form';
import { view as descView } from './description';
import {
  overrideButton as gbOverrideButton,
  playButtons as gbPlayButtons,
} from './gamebook/gamebook-buttons';
import type { StudyCtrl, ToolTab } from './interfaces';
import { view as inviteFormView } from './invite-form';
import { view as notifView } from './notif';
import { view as serverEvalView } from './server-eval';
import { view as chapterView } from './study-chapters';
import { view as studyFormView } from './study-form';
import { view as memberView } from './study-members';
import { view as studyShareView } from './study-share';
import { view as tagsView } from './study-tags';
import { formView as topicsFormView, view as topicsView } from './topics';

interface ToolButtonOpts {
  ctrl: StudyCtrl;
  tab: ToolTab;
  hint: string;
  icon: VNode;
  onClick?: () => void;
  count?: number | string;
}

function toolButton(opts: ToolButtonOpts): VNode {
  return h(
    `span.${opts.tab}`,
    {
      attrs: { title: opts.hint },
      class: { active: opts.tab === opts.ctrl.vm.toolTab() },
      hook: bind(
        'mousedown',
        () => {
          if (opts.onClick) opts.onClick();
          opts.ctrl.vm.toolTab(opts.tab);
        },
        opts.ctrl.redraw,
      ),
    },
    [opts.count ? h('count.data-count', { attrs: { 'data-count': opts.count } }) : null, opts.icon],
  );
}

function buttons(root: AnalyseCtrl): VNode {
  const ctrl: StudyCtrl = root.study!;
  return h('div.study__buttons', [
    h('div.left-buttons.tabs-horiz', [
      toolButton({
        ctrl,
        tab: 'study',
        hint: '',
        icon: iconTag(icons.study),
      }),
      toolButton({
        ctrl,
        tab: 'members',
        hint: '',
        icon: iconTag(icons.people),
      }),
      toolButton({
        ctrl,
        tab: 'tags',
        hint: i18n('study:tags'),
        icon: iconTag(icons.tag),
      }),
      toolButton({
        ctrl,
        tab: 'comments',
        hint: i18n('study:commentThisPosition'),
        icon: iconTag(icons.talk),
        onClick() {
          ctrl.commentForm.start(ctrl.data.chapter.id, root.path, root.node);
        },
        count: (root.node.comments || []).length,
      }),
      toolButton({
        ctrl,
        tab: 'serverEval',
        hint: i18n('computerAnalysis'),
        icon: iconTag(icons.barChart),
        count: root.data.analysis && '•',
      }),
      toolButton({
        ctrl,
        tab: 'share',
        hint: i18n('study:shareAndExport'),
        icon: iconTag(icons.share),
      }),
    ]),
    h('div.right', gbOverrideButton(ctrl)),
  ]);
}

function tags(ctrl: StudyCtrl): VNode {
  return h('div.study__tags', [tagsView(ctrl)]);
}

function info(ctrl: StudyCtrl): VNode {
  const icon = ctrl.data.icon || 'study';
  const owner = ctrl.members.owner()?.user || { name: 'lishogi' };

  return h('div.study__info', [
    h('div.study__title', { attrs: { title: ctrl.data.name } }, [
      h('span.icon', {
        key: icon,
        hook: {
          insert: vnode => {
            (vnode.elm as HTMLElement).innerHTML = svgSprite('study', icon);
          },
        },
      }),
      h('h1', ctrl.data.name),
      h('div.actions', [
        ctrl.members.isOwner()
          ? h(
              'span.action.more',
              {
                hook: bind('click', () => ctrl.form.open(!ctrl.form.open()), ctrl.redraw),
              },
              iconTag(icons.gear),
            )
          : undefined,
        h(
          'span.action.like.text',
          {
            class: { liked: ctrl.data.liked },
            attrs: {
              'data-icon': ctrl.data.liked ? icons.heartFull : icons.heartOutline,
              title: `${i18n('study:like')} (${ctrl.data.likes})`,
            },
            hook: bind('click', ctrl.toggleLike),
          },
          h('strong', ctrl.data.likes),
        ),
      ]),
    ]),
    chapterView(ctrl),
    h('div.study__meta', [
      ctrl.data.description ? h('p.study__meta-desc', ctrl.data.description) : undefined,
      h('ul.study__meta-info', [
        h(
          'li',
          h(
            'a.user-link.ulpt',
            {
              attrs: { href: `/@/${owner.name.toLowerCase()}` },
            },
            [owner.patron ? h('i.line.patron') : undefined, owner.name],
          ),
        ),
        h('li', i18nPluralSame('study:nbChapters', ctrl.chapters.list().length)),
        ctrl.data.lang ? h('li', allLangs[ctrl.data.lang] || ctrl.data.lang) : undefined,
        h(
          'li',
          h(
            'span.timeago',
            {
              attrs: {
                datetime: ctrl.data.createdAt,
                title: new Date(ctrl.data.createdAt).toLocaleString(),
              },
            },
            window.lishogi.timeago.format(ctrl.data.createdAt),
          ),
        ),
        ctrl.data.postGameStudy?.gameId
          ? h(
              'li',
              h(
                'a',
                {
                  attrs: {
                    target: '_blank',
                    href: `/${ctrl.data.postGameStudy.gameId}`,
                  },
                },
                ctrl.data.postGameStudy.gameId,
              ),
            )
          : undefined,
      ]),
    ]),
    topicsView(ctrl),
  ]);
}

export function side(ctrl: StudyCtrl): VNode {
  return h('div.study__side', [h('div.chapter__side', chapterView(ctrl))]);
}

interface ModeSwitchOpts {
  id: string;
  label: string;
  title: string;
  info: string;
  on: boolean;
  warn: boolean;
  count?: number;
  toggle: () => void;
  redraw: Redraw;
}

function modeSwitch(opts: ModeSwitchOpts): VNode {
  const id = `study-mode-${opts.id}`;
  return h('div.mode', { key: opts.id, class: { warn: opts.warn }, attrs: { title: opts.title } }, [
    h(`input#${id}`, {
      attrs: { type: 'checkbox', checked: opts.on },
      hook: {
        // sync can turn off without a click
        postpatch: (_, vnode) => {
          (vnode.elm as HTMLInputElement).checked = opts.on;
        },
        insert: vnode => {
          const el = vnode.elm as HTMLElement;
          el.addEventListener('change', () => {
            // a focused input blocks the keyboard shortcuts
            if (!el.matches(':focus-visible')) el.blur();
            opts.toggle();
            opts.redraw();
          });
        },
      },
    }),
    h('label', { attrs: { for: id } }, [
      h('strong', [opts.label, opts.count ? h('span.mode__count', opts.count) : undefined]),
      h('span.mode__info', opts.info),
    ]),
  ]);
}

export function modes(ctrl: StudyCtrl): MaybeVNode {
  const canContribute = ctrl.members.canContribute();
  const inLesson = !!ctrl.gamebookPlay();
  const { sticky, write } = ctrl.vm.mode;

  const showSync = ctrl.data.features.sticky && (canContribute || ctrl.isUpdatedRecently());
  const showRec = canContribute && !inLesson;
  if (!showSync && !showRec) return;

  return h('div.study__modes', [
    showSync
      ? modeSwitch({
          id: 'sync',
          label: 'SYNC',
          title: i18n('study:allSyncMembersRemainOnTheSamePosition'),
          info: sticky ? i18n('study:syncOnInfo') : i18n('study:syncOffInfo'),
          on: sticky,
          warn: !sticky && !inLesson,
          count: ctrl.vm.behind,
          toggle: ctrl.toggleSticky,
          redraw: ctrl.redraw,
        })
      : undefined,
    showRec
      ? modeSwitch({
          id: 'rec',
          label: 'REC',
          title: i18n('study:shareChanges'),
          info: write ? i18n('study:recOnInfo') : i18n('study:recOffInfo'),
          on: write,
          warn: !write,
          toggle: ctrl.toggleWrite,
          redraw: ctrl.redraw,
        })
      : undefined,
  ]);
}

export function contextMenu(ctrl: StudyCtrl, path: Tree.Path, node: Tree.Node): VNode[] {
  return ctrl.vm.mode.write
    ? [
        h(
          'a',
          {
            attrs: dataIcon(icons.talk),
            hook: bind('click', () => {
              ctrl.vm.toolTab('comments');
              ctrl.commentForm.start(ctrl.data.chapter.id, path, node);
            }),
          },
          i18n('study:commentThisMove'),
        ),
      ]
    : [];
}

export function overboard(ctrl: StudyCtrl): MaybeVNode {
  if (ctrl.chapters.newForm.vm.open) return chapterNewFormView(ctrl.chapters.newForm);
  if (ctrl.chapters.editForm.current()) return chapterEditFormView(ctrl.chapters.editForm);
  if (ctrl.members.inviteForm.open()) return inviteFormView(ctrl.members.inviteForm);
  if (ctrl.topics.open()) return topicsFormView(ctrl.topics);
  if (ctrl.form.open()) return studyFormView(ctrl.form);
  return undefined;
}

export function underboard(ctrl: AnalyseCtrl): MaybeVNodes {
  const study = ctrl.study!;
  const toolTab = study.vm.toolTab();
  if (study.gamebookPlay()) return [descView(study), gbPlayButtons(ctrl), info(study)];
  let panel: VNode | undefined;
  switch (toolTab) {
    case 'study':
      panel = info(study);
      break;
    case 'members':
      panel = memberView(study);
      break;
    case 'tags':
      panel = tags(study);
      break;
    case 'comments':
      panel = study.vm.mode.write
        ? commentForm.view(ctrl)
        : commentForm.viewDisabled(
            ctrl,
            study.members.canContribute()
              ? i18n('study:pressRecToComment')
              : i18n('study:onlyMembersCanComment'),
          );
      break;
    case 'serverEval':
      panel = serverEvalView(study.serverEval);
      break;
    case 'share':
      panel = studyShareView(study.share);
      break;
  }
  return [notifView(study.notif), descView(study), buttons(ctrl), panel];
}
