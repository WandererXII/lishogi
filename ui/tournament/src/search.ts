import { icons } from 'common/icons';
import { bind, type MaybeVNodes } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from './ctrl';

export function searchOr(ctrl: TournamentController, nodes: MaybeVNodes): MaybeVNodes {
  return [button(ctrl), ...(ctrl.searching ? [input(ctrl)] : nodes)];
}

function button(ctrl: TournamentController): VNode {
  return h('button.fbt', {
    class: { active: ctrl.searching },
    attrs: {
      'data-icon': ctrl.searching ? icons.cancel : icons.search,
      title: i18n('searchTournamentPlayers'),
    },
    hook: bind('click', ctrl.toggleSearch, ctrl.redraw),
  });
}

function input(ctrl: TournamentController): VNode {
  return h(
    'div.search',
    h('input', {
      hook: {
        insert(vnode) {
          requestAnimationFrame(() => {
            const el = vnode.elm as HTMLInputElement;
            el.addEventListener('input', () => el.setCustomValidity(''));
            function jump(id: string) {
              ctrl.jumpToPageOf(id).then(found => {
                if (found) el.value = '';
                else {
                  el.setCustomValidity(i18n('noPlayerFound'));
                  el.reportValidity();
                }
              });
            }
            window.lishogi.userAutocomplete(el, {
              tour: ctrl.data.id,
              focus: true,
              onSelect: user => jump(user.id),
              onEnter: jump,
            });
          });
        },
      },
    }),
  );
}
