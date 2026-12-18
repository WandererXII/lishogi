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
          $(selector).replaceWith($(html).find(selector));
          init();
          window.lishogi.pubsub.emit('content_loaded');
        })
        .catch(() => {
          if (id === reloadId) setTimeout(window.lishogi.reload, 1500);
        });
    accepting = false;
  }

  function init() {
    $<HTMLAnchorElement>('#challenge-redirect').each(function (this: HTMLAnchorElement) {
      location.href = this.href;
    });
    $(selector)
      .find('form.accept')
      .on('submit', function () {
        accepting = true;
        $(this).html('<span class="ddloader"></span>');
      });
    $(selector)
      .find<HTMLFormElement>('form.xhr')
      .on('submit', function (this: HTMLFormElement, e) {
        e.preventDefault();
        const $form = $(this);
        const content = $form.html();
        window.lishogi.xhr.formToXhr(this).then(reload, () => {
          $form.html(content);
          window.lishogi.announce({ msg: i18n('failedToCancelChallenge') });
        });
        $form.html('<span class="ddloader"></span>');
      });
    $(selector)
      .find<HTMLInputElement>('input.friend-autocomplete')
      .each(function () {
        const $input = $(this);
        window.lishogi.userAutocomplete(this, {
          focus: true,
          friend: true,
          onSelect: () => {
            $input.parents('form').trigger('submit');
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
