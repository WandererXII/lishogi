import { spinnerHtml } from 'common/spinner';
import { debounce } from 'common/timings';

// see FormTimer.scala
const minFormAge = 3000;

window.lishogi.ready.then(() => {
  const readyAt = performance.now() + minFormAge;
  const form = document.querySelector<HTMLFormElement>('#signup_form')!;
  const exists = form.querySelector('.username-exists')!;
  const username = form.querySelector<HTMLInputElement>('input[name="username"]')!;

  const currentName = () => username.value.trim();

  const usernameCheck = debounce(() => {
    const name = currentName();
    if (name.length >= 2)
      window.lishogi.xhr
        .json('GET', '/api/player/autocomplete', {
          url: { term: name, exists: true },
        })
        .then(res => {
          // the name may have changed since
          if (name === currentName()) exists.classList.toggle('none', !res);
        });
  }, 300);

  for (const event of ['input', 'change'])
    username.addEventListener(event, () => {
      exists.classList.add('none');
      usernameCheck();
    });

  let submitting = false;
  form.addEventListener('submit', e => {
    if (submitting) {
      e.preventDefault();
      return;
    }
    submitting = true;

    const button = form.querySelector<HTMLButtonElement>('button.submit')!;
    button.disabled = true;
    button.removeAttribute('data-icon');
    button.classList.add('frameless');
    button.innerHTML = spinnerHtml;

    const wait = readyAt - performance.now();
    if (wait > 0) {
      e.preventDefault();
      setTimeout(() => form.submit(), wait);
    }
  });

  // back button: the restored page would still be locked
  window.addEventListener('pageshow', e => {
    if (e.persisted) window.location.reload();
  });
});
