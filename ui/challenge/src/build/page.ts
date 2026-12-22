import { wsConnect, wsSend } from 'common/ws';
import { i18n } from 'i18n';

function main(opts: any): void {
  let accepting: boolean;
  let reloadId = 0;
  const selector = '.challenge-page';

  wsConnect(`/challenge/${opts.data.challenge.id}/socket/v5`, opts.data.socketVersion, {
    options: { reloadOnResume: true },
    events: { reload },
  });

  function reload() {
    const id = ++reloadId;
    if (!accepting)
      window.lishogi.xhr
        .text('GET', opts.xhrUrl)
        .then(html => {
          // an older response must not replace a newer page
          if (id !== reloadId) return;
          const page = new DOMParser().parseFromString(html, 'text/html').querySelector(selector);
          if (page) document.querySelector(selector)?.replaceWith(page);
          init();
          window.lishogi.pubsub.emit('content_loaded');
        })
        .catch(() => {
          if (id === reloadId) setTimeout(window.lishogi.reload, 1500);
        });
    accepting = false;
  }

  function init() {
    const redirect = document.querySelector<HTMLAnchorElement>('#challenge-redirect');
    if (redirect) location.href = redirect.href;

    const page = document.querySelector(selector);
    if (!page) return;

    page.querySelectorAll('form.accept').forEach(form => {
      form.addEventListener('submit', () => {
        accepting = true;
        form.innerHTML = '<span class="ddloader"></span>';
      });
    });
    page.querySelectorAll<HTMLFormElement>('form.xhr').forEach(form => {
      form.addEventListener('submit', e => {
        e.preventDefault();
        const content = form.innerHTML;
        window.lishogi.xhr.formToXhr(form).then(reload, () => {
          form.innerHTML = content;
          window.lishogi.announce({ msg: i18n('failedToCancelChallenge') });
        });
        form.innerHTML = '<span class="ddloader"></span>';
      });
    });
    page.querySelectorAll<HTMLInputElement>('input.friend-autocomplete').forEach(input => {
      window.lishogi.userAutocomplete(input, {
        focus: true,
        friend: true,
        onSelect: () => {
          input.form?.submit();
        },
      });
    });
  }

  init();

  function pingNow() {
    if (document.getElementById('ping-challenge')) {
      wsSend('ping');
      setTimeout(pingNow, 9000);
    }
  }

  pingNow();
}

window.lishogi.registerModule(__bundlename__, main);
