import { icons } from 'common/icons';
import { modal } from 'common/modal';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type LobbyController from '../../ctrl';
import { bindActivate, modalKeyboardHooks } from '../util';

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

  el.querySelectorAll('.f-real_time').forEach(e => {
    e.classList.toggle('none', isSeek);
  });
  el.querySelectorAll('.f-seeks').forEach(e => {
    e.classList.toggle('none', !isSeek);
  });

  const save = () => ctrl.filter.save(el.querySelector('form')!);

  inputs.forEach(input => {
    input.addEventListener('change', save);
  });
  el.querySelector('button.reset')?.addEventListener('click', () => {
    ctrl.filter.save(null);
    ctrl.closeFilter();
  });
  el.querySelector('button.apply')?.addEventListener('click', ctrl.closeFilter);
}

export function toggle(ctrl: LobbyController, nbFiltered: number): VNode {
  const hasFiltered = nbFiltered > 0;
  return h(
    'i.toggle.toggle-filter',
    {
      class: { 'games-filtered': hasFiltered },
      hook: bindActivate('mousedown', ctrl.filter.toggle, ctrl.redraw),
      attrs: {
        tabindex: 0,
        role: 'button',
        'data-icon': icons.filter,
        title: hasFiltered ? `${i18n('filterGames')}: ${nbFiltered}` : i18n('filterGames'),
      },
    },
    hasFiltered ? h('small', nbFiltered < 10 ? nbFiltered : '9+') : undefined,
  );
}

export function filterModal(ctrl: LobbyController): VNode {
  return modal({
    class: 'lobby-filter',
    key: 'filter',
    onClose: ctrl.closeFilter,
    content: [
      h('h3', i18n('filterGames')),
      h('div.hook__filters', {
        hook: modalKeyboardHooks({
          onClose: ctrl.closeFilter,
          // Enter on a checkbox would press the first button of the form, which is reset
          onKeydown: e => {
            if (e.key !== 'Enter' || !(e.target instanceof HTMLInputElement)) return;
            e.preventDefault();
            if (!e.repeat) ctrl.closeFilter();
          },
          onInsert: el => {
            window.lishogi.xhr
              .text('GET', '/setup/filter', undefined, { cache: 'default' })
              .then(html => {
                el.innerHTML = html;
                initialize(ctrl, el);
                if (el.isConnected) el.querySelector('input')?.focus();
              });
          },
        }),
      }),
    ],
  });
}
