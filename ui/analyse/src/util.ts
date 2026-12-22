import { dataIcon } from 'common/snabbdom';
import { i18n } from 'i18n';
import { notationsWithColor } from 'shogi/notation';
import { h, type VNode } from 'snabbdom';

export const emptyRedButton = 'button.button.button-red.button-empty';

export function iconTag(icon: string): VNode {
  return h('i', { attrs: dataIcon(icon) });
}

export function nodeFullName(node: Tree.Node): VNode {
  if (node.notation)
    return h('span', [
      `${node.ply}. `,
      h(
        `span${notationsWithColor() ? `.color-icon.${node.ply % 2 ? 'sente' : 'gote'}` : ''}`,
        node.notation,
      ),
    ]);
  return h('span', i18n('initialPosition'));
}

export function titleNameToId(titleName: string): string {
  const split = titleName.split(' ');
  return (split.length === 1 ? split[0] : split[1]).toLowerCase();
}

export function baseUrl() {
  return `${window.location.protocol}//${window.location.host}`;
}

export function option(value: string, current: string | undefined, name: string): VNode {
  return h(
    'option',
    {
      attrs: {
        value: value,
        selected: value === current,
      },
    },
    name,
  );
}

export function scrollTo(el: HTMLElement | undefined, target: HTMLElement | null): void {
  if (el && target) el.scrollTop = target.offsetTop - el.offsetHeight / 2 + target.offsetHeight / 2;
}
