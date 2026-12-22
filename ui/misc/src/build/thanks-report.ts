import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  const $button = $('button.report-block');
  const $label = $button.find('span');
  const label = $label.text();
  $button.on('click', () => {
    $button.prop('disabled', true);
    $label.text(i18n('blocking'));
    window.lishogi.xhr
      .json('POST', $button.data('action'))
      .then(res => {
        if (!res.blocking) throw res;
        $label.text(i18n('blocked'));
      })
      .catch(() => {
        $label.text(label);
        $button.prop('disabled', false);
        window.lishogi.announce({ msg: i18n('failedToBlock') });
      });
  });
});
