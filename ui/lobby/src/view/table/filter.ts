import { icons } from 'common/icons';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type LobbyController from '../../ctrl';
import { bindActivate } from '../util';

function initialize(ctrl: LobbyController, el: HTMLElement) {
  const f = ctrl.filter.data?.form;
  const isSeek: boolean = ctrl.tab === 'seeks';
  const inputs = el.querySelectorAll('input');

  if (f)
    Object.keys(f).forEach(k => {
      const input = el.querySelector<HTMLInputElement>(`input[name="${k}"]`);
      // keys saved while signed in (mode, anonymous) are not in the guest form
      if (!input) return;
      // the filter form only has checkboxes
      input.checked = true;
    });
  else
    inputs.forEach(input => {
      input.checked = true;
    });

  document.querySelectorAll('.f-real_time').forEach(e => {
    e.classList.toggle('none', isSeek);
  });
  document.querySelectorAll('.f-seeks').forEach(e => {
    e.classList.toggle('none', !isSeek);
  });

  const save = () => ctrl.filter.save(el.querySelector('form')!);

  inputs.forEach(input => {
    input.addEventListener('change', save);
  });
  el.querySelector('button.reset')?.addEventListener('click', () => {
    ctrl.filter.save(null);
    ctrl.filter.open = false;
    ctrl.redraw();
  });
  el.querySelector('button.apply')?.addEventListener('click', () => {
    ctrl.filter.open = false;
    ctrl.redraw();
  });

  window.lishogi.mousetrap.bind('esc', () => {
    if (ctrl.filter.open) {
      ctrl.filter.open = false;
      ctrl.redraw();
    }
  });
}

export function toggle(ctrl: LobbyController, nbFiltered: number): VNode {
  const filter = ctrl.filter;
  const hasFiltered = !filter.open && nbFiltered > 0;
  return h(
    'i.toggle.toggle-filter',
    {
      class: { 'games-filtered': hasFiltered, active: filter.open },
      hook: bindActivate('mousedown', filter.toggle, ctrl.redraw),
      attrs: {
        tabindex: 0,
        role: 'button',
        'data-icon': filter.open ? icons.cancel : icons.filter,
        title: hasFiltered
          ? `${i18n('filterGames')}: ${nbFiltered}`
          : !filter.open
            ? i18n('filterGames')
            : i18n('close'),
      },
    },
    hasFiltered ? h('small', nbFiltered < 10 ? nbFiltered : '9+') : undefined,
  );
}

export function render(ctrl: LobbyController): VNode {
  return h('div.hook__filters', {
    hook: {
      insert(vnode) {
        const el = vnode.elm as HTMLElement;
        window.lishogi.xhr
          .text('GET', '/setup/filter', undefined, { cache: 'default' })
          .then(html => {
            el.innerHTML = html;
            initialize(ctrl, el);
          });
      },
    },
  });
}
