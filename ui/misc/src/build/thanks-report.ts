import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  const button = document.querySelector<HTMLButtonElement>('button.report-block');
  const labelEl = button?.querySelector('span');
  if (!button || !labelEl) return;
  const label = labelEl.textContent;
  button.addEventListener('click', () => {
    button.disabled = true;
    labelEl.textContent = i18n('blocking');
    window.lishogi.xhr
      .json('POST', button.dataset.action!)
      .then(res => {
        if (!res.blocking) throw res;
        labelEl.textContent = i18n('blocked');
      })
      .catch(() => {
        labelEl.textContent = label;
        button.disabled = false;
        window.lishogi.announce({ msg: i18n('failedToBlock') });
      });
  });
});
