import { i18n, i18nFormat } from 'i18n';

const selector = '.auth-login form';

window.lishogi.ready.then(() => {
  load($(selector));
});

function load($f: JQuery): void {
  $f.on('submit', () => {
    $f.find('.submit').prop('disabled', true);

    window.lishogi.xhr
      .formToXhr($f[0] as HTMLFormElement)
      .then(res => res.text())
      .then(res => {
        if (res === 'MissingTotpToken' || res === 'InvalidTotpToken') {
          $f.find('.one-factor').hide();
          $f.find('.two-factor').show();
          requestAnimationFrame(() => {
            $f.find('.two-factor input').val('').trigger('focus');
          });
          $f.find('.submit').prop('disabled', false);
          if (res === 'InvalidTotpToken') $f.find('.two-factor .error').show();
        } else location.href = res.startsWith('ok:') ? res.slice(3) : '/';
      })
      .catch(async error => {
        const retry = (msg: string) => {
          $f.find('.submit').prop('disabled', false);
          alert(msg);
        };
        // no response at all when the network fails
        if (!(error instanceof Response)) return retry(i18nFormat('errorOccurredX', error));
        try {
          const responseText = await error.text();
          const el = $($.parseHTML(responseText)).find(selector);
          if (el.length) {
            $f.replaceWith(el);
            load($(selector));
          } else
            retry(responseText || `${error.statusText}. ${i18n('pleaseWaitBeforeTryingAgain')}`);
        } catch (e) {
          retry(i18nFormat('errorOccurredX', e));
        }
      });
    return false;
  });
}
