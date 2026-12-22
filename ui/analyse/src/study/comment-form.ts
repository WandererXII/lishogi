import { type Prop, prop } from 'common/common';
import throttle from 'common/throttle';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import { currentComments } from './study-comments';

interface Current {
  chapterId: string;
  path: Tree.Path;
  node: Tree.Node;
}

export class CommentForm {
  current: Prop<Current | null> = prop<Current | null>(null);
  opening: Prop<boolean> = prop(false);
  constructor(readonly root: AnalyseCtrl) {}

  // one throttle per position, with the target and REC state taken when typing
  private savers: Record<string, (text: string) => void> = {};

  submit = (text: string): void => {
    const cur = this.current();
    if (!cur || !this.root.study!.isWriting()) return;
    const { chapterId: ch, path } = cur;
    const key = `${ch} ${path}`;
    this.savers[key] ??= throttle(500, (text: string) =>
      this.root.socket.send('setComment', { ch, path, text }),
    );
    this.savers[key](text);
  };

  start = (chapterId: string, path: Tree.Path, node: Tree.Node): void => {
    this.opening(true);
    this.current({ chapterId, path, node });
    this.root.userJump(path);
  };

  onSetPath = (chapterId: string, path: Tree.Path, node: Tree.Node): void => {
    const cur = this.current();
    if (cur && (path !== cur.path || chapterId !== cur.chapterId || cur.node !== node)) {
      cur.chapterId = chapterId;
      cur.path = path;
      cur.node = node;
    }
  };
  delete = (chapterId: string, path: Tree.Path, id: string): void => {
    this.root.study!.makeChange('deleteComment', { ch: chapterId, path, id });
  };
}

export const viewDisabled = (root: AnalyseCtrl, why: string): VNode =>
  h('div.study__comments', [currentComments(root, true), h('div.study__message', why)]);

export function view(root: AnalyseCtrl): VNode {
  const study = root.study!;
  const ctrl = study.commentForm;
  const current = ctrl.current();
  if (!current) return viewDisabled(root, i18n('study:selectMoveToComment'));
  const setupTextarea = (vnode: VNode, old?: VNode) => {
    const el = vnode.elm as HTMLInputElement;
    const newKey = current.chapterId + current.path;
    if (!old || (old?.data && old.data.path !== newKey)) {
      const mine = (current.node.comments || []).find(
        (c: any) => c.by?.id && c.by.id === ctrl.root.opts.userId,
      );
      el.value = mine ? mine.text : '';
    }
    if (vnode.data) vnode.data.path = newKey;

    if (ctrl.opening()) {
      requestAnimationFrame(() => el.focus());
      ctrl.opening(false);
    }
  };

  return h('div.study__comments', [
    currentComments(root, !study.members.canContribute()),
    h('form.form3', [
      h('textarea#comment-text.form-control', {
        hook: {
          insert(vnode) {
            setupTextarea(vnode);
            const el = vnode.elm as HTMLInputElement;
            el.oninput = () => ctrl.submit(el.value);
            const heightStore = window.lishogi.storage.make('study.comment.height');
            el.onmouseup = () => heightStore.set(`${el.offsetHeight}`);
            el.style.height = `${Number.parseInt(heightStore.get() || '80')}px`;

            el.addEventListener('keydown', e => {
              if (e.code === 'Escape') el.blur();
            });
          },
          postpatch: (old, vnode) => setupTextarea(vnode, old),
        },
      }),
    ]),
  ]);
}
