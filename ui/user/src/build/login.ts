import { i18n, i18nFormat } from 'i18n';

const selector = '.auth-login form';

window.lishogi.ready.then(() => {
  load(document.querySelector<HTMLFormElement>(selector)!);
});

function load(form: HTMLFormElement): void {
  const oneFactor = form.querySelector('.one-factor')!;
  const twoFactor = form.querySelector('.two-factor')!;
  const setDisabled = (v: boolean) =>
    form.querySelectorAll<HTMLButtonElement>('.submit').forEach(button => {
      button.disabled = v;
    });

  form.addEventListener('submit', e => {
    e.preventDefault();
    setDisabled(true);

    window.lishogi.xhr
      .formToXhr(form)
      .then(res => res.text())
      .then(res => {
        if (res === 'MissingTotpToken' || res === 'InvalidTotpToken') {
          oneFactor.classList.add('none');
          twoFactor.classList.remove('none');
          const input = twoFactor.querySelector('input')!;
          input.value = '';
          input.focus();
          setDisabled(false);
          if (res === 'InvalidTotpToken')
            twoFactor.querySelector('.error')!.classList.remove('none');
        } else location.href = res.startsWith('ok:') ? res.slice(3) : '/';
      })
      .catch(async error => {
        const retry = (msg: string) => {
          setDisabled(false);
          alert(msg);
        };
        // no response at all when the network fails
        if (!(error instanceof Response)) return retry(i18nFormat('errorOccurredX', error));
        try {
          const responseText = await error.text();
          const newForm = new DOMParser()
            .parseFromString(responseText, 'text/html')
            .querySelector<HTMLFormElement>(selector);
          if (newForm) {
            form.replaceWith(newForm);
            load(newForm);
          } else
            retry(responseText || `${error.statusText}. ${i18n('pleaseWaitBeforeTryingAgain')}`);
        } catch (e) {
          retry(i18nFormat('errorOccurredX', e));
        }
      });
  });
}
