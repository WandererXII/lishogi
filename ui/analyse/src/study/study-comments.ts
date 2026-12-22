import { icons } from 'common/icons';
import { richHTML } from 'common/rich-text';
import { bind } from 'common/snabbdom';
import { i18n, i18nFormat, i18nVdom } from 'i18n';
import { replaceI18nPatterns } from 'shogi/advice';
import { usiToNotation } from 'shogi/notation';
import { h, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import { nodeFullName } from '../util';
import type { StudyCtrl } from './interfaces';

function authorDom(author: Tree.CommentAuthor) {
  if (!author) return i18n('unknown');
  if (typeof author === 'string') return author;
  else
    return h(
      'span.user-link.ulpt',
      {
        attrs: { 'data-href': `/@/${author.id}` },
      },
      author.name,
    );
}

export function authorText(author: Tree.CommentAuthor): string {
  if (!author) return '';
  if (typeof author === 'string') return `[${author}]`;
  else return `[${author.name}]`;
}

export function currentComments(ctrl: AnalyseCtrl, includingMine: boolean): VNode | undefined {
  if (!ctrl.node.comments) return;
  const node = ctrl.node;
  const study: StudyCtrl = ctrl.study!;
  const comments = node.comments!;
  if (!comments.length) return;
  return h(
    'div',
    comments.map((comment: Tree.Comment) => {
      const by: any = comment.by;
      const isMine = by.id && ctrl.opts.userId === by.id;
      if (!includingMine && isMine) return undefined;
      const canDelete = isMine || study.members.isOwner();
      return h(`div.study__comment.${comment.id}`, [
        canDelete && study.vm.mode.write
          ? h('a.edit', {
              attrs: {
                'data-icon': icons.trashBin,
                title: i18n('delete'),
              },
              hook: bind(
                'click',
                _ => {
                  if (confirm(i18nFormat('study:deleteCommentOfX', authorText(by))))
                    study.commentForm.delete(study.data.chapter.id, ctrl.path, comment.id);
                },
                ctrl.redraw,
              ),
            })
          : null,
        ...(node.usi
          ? i18nVdom('study:xOnY', authorDom(by), h('span.node.inlined', nodeFullName(node)))
          : [authorDom(by)]),
        ': ',
        h('div.text', {
          hook: richHTML(
            usiToNotation(
              node,
              ctrl.path ? ctrl.tree.parentNode(ctrl.path) : undefined,
              ctrl.data.game.variant.key,
              replaceI18nPatterns(comment.text),
            ),
          ),
        }),
      ]);
    }),
  );
}
