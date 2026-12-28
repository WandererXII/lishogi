import { createIconSelector, svgSprite } from 'common/icon-selector';

window.lishogi.ready.then(() => {
  const form = document.querySelector('.form3')!;
  const formatSelect = document.querySelector<HTMLSelectElement>('#form3-format');
  const timeControlSelect = document.querySelector<HTMLSelectElement>(
    '#form3-timeControlSetup_timeControl',
  );

  function updateFormatClass() {
    form.classList.remove('f-arena', 'f-robin', 'f-organized');
    form.classList.add(`f-${formatSelect?.value}`);
  }
  function updateTimeControlClass() {
    const isRealTime = timeControlSelect?.value === '1';
    form.classList.toggle('f-rt', isRealTime);
    form.classList.toggle('f-corres', !isRealTime);
  }

  updateFormatClass();
  updateTimeControlClass();

  formatSelect?.addEventListener('change', updateFormatClass);
  timeControlSelect?.addEventListener('change', updateTimeControlClass);

  const selectorInputEl = document.getElementById('form3-icon') as HTMLInputElement;
  const selectorEl = document.getElementById('icon-selector')!;
  selectorEl.innerHTML = '<div class="icon"></div>';
  function updateIconSelectorDisplay(icon: string | undefined) {
    const selectorIcon = selectorEl.getElementsByClassName('icon')[0];
    selectorIcon.innerHTML = icon ? svgSprite('tour', icon) : '';
  }
  updateIconSelectorDisplay(selectorInputEl.value);
  let selector: any;
  selectorEl.addEventListener('click', () => {
    if (selector) selector.toggle();
    else
      selector = createIconSelector(selectorEl, selectorInputEl.value || '', 'tour', key => {
        selectorInputEl.value = key;
        updateIconSelectorDisplay(key);
      });
  });

  document.querySelectorAll('.form-fieldset--toggle').forEach(fieldset => {
    const toggle = () => fieldset.classList.toggle('form-fieldset--toggle-off');
    const legend = fieldset.querySelector<HTMLElement>(':scope > legend');
    legend?.addEventListener('click', toggle);
    legend?.addEventListener('keypress', e => {
      if (e.key === 'Enter') toggle();
    });
  });

  document
    .querySelectorAll<HTMLInputElement>('main form .flatpickr')
    .forEach((el: HTMLInputElement) => {
      // server limits: start within a year, up to a third of a year long
      const maxDate = new Date();
      maxDate.setFullYear(maxDate.getFullYear() + 1);
      if (el.id === 'form3-finishDate') maxDate.setDate(maxDate.getDate() + 122);
      const fp = window.flatpickr(el, {
        minDate: !el.value ? new Date(Date.now() + 1000 * 60) : undefined,
        maxDate,
        dateFormat: 'Z',
        altInput: true,
        altFormat: 'Y-m-d h:i K',
        enableTime: true,
        time_24hr: true,
        disableMobile: true,
        locale: document.documentElement.lang as any,
      });
      if (el.classList.contains('flatpickr--disabled')) fp._input.disabled = true;
    });
});
