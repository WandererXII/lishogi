// collapsible sections rendered by `form3.fieldset`
export function initFieldsets(): void {
  document.querySelectorAll('.form-fieldset--toggle').forEach(fieldset => {
    const toggle = () => fieldset.classList.toggle('form-fieldset--toggle-off');
    const legend = fieldset.querySelector<HTMLElement>(':scope > legend');
    legend?.addEventListener('click', toggle);
    legend?.addEventListener('keypress', e => {
      if (e.key === 'Enter') toggle();
    });
  });
}
