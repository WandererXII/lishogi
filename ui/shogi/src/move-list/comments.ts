import { enrichText, innerHTML } from 'common/rich-text';
import { escapeHtml } from 'common/string';
import { h, type VNode } from 'snabbdom';
import { adviceCommentClass, replaceI18nPatterns } from '../advice';
import { usiToNotation } from '../notation';

const mainlineMaxLength = 400;
const inlineMaxLength = 300;

export interface CommentOpts {
  variant: VariantKey;
  hidden?: (comment: Tree.Comment) => boolean;
}

export function commentAuthorText(author: Tree.CommentAuthor): string {
  return author ? `[${commentAuthorName(author)}]` : '';
}

function commentAuthorName(author: NonNullable<Tree.CommentAuthor>): string {
  return typeof author === 'string' ? author : author.name;
}

export function renderMainlineComments(
  node: Tree.Node,
  parent: Tree.Node,
  opts: CommentOpts | undefined,
  classNames: string[] = [],
): VNode[] {
  const comments = visibleComments(node, opts);
  const withAuthor = comments.some(c => c.by !== comments[0].by);
  return comments.map(comment => {
    const judgement = adviceCommentClass(comment.text, node.glyphs);
    const sel = ['comment', ...classNames, ...(judgement ? [judgement] : [])].join('.');
    return renderComment(sel, comment, node, parent, opts!.variant, mainlineMaxLength, withAuthor);
  });
}

export function renderInlineComments(
  node: Tree.Node,
  parent: Tree.Node,
  opts: CommentOpts | undefined,
): VNode[] {
  const comments = visibleComments(node, opts);
  return comments.map(comment =>
    renderComment(
      'comment',
      comment,
      node,
      parent,
      opts!.variant,
      inlineMaxLength,
      comments.length > 1,
    ),
  );
}

function visibleComments(node: Tree.Node, opts: CommentOpts | undefined): Tree.Comment[] {
  return opts ? (node.comments || []).filter(c => !opts.hidden?.(c)) : [];
}

function renderComment(
  sel: string,
  comment: Tree.Comment,
  node: Tree.Node,
  parent: Tree.Node,
  variant: VariantKey,
  maxLength: number,
  withAuthor: boolean,
): VNode {
  const by =
    withAuthor && comment.by
      ? `<span class="by">${escapeHtml(commentAuthorName(comment.by))}</span>`
      : '';
  const text = truncate(comment.text, maxLength);
  return h(sel, {
    hook: innerHTML(
      by + text,
      () => by + enrichText(usiToNotation(node, parent, variant, replaceI18nPatterns(text))),
    ),
  });
}

function truncate(text: string, maxLength: number): string {
  return text.length > maxLength ? `${text.slice(0, maxLength - 10)} [...]` : text;
}
