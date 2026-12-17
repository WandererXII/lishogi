import { debounce } from 'common/timings';
import { setupTranslator } from 'i18n/translator';
// @ts-ignore
import tablesort from 'tablesort';

const $toggle = $('.mod-zone-toggle');
const $zone = $('.mod-zone');
let nbOthers = 100;
let source: EventSource | undefined;
let actionPending = false;

function streamLoad() {
  source?.close(); // an older load must not overwrite the sections of this one
  const stream = new EventSource(`${$toggle.attr('href')}?nbOthers=${nbOthers}`);
  source = stream;
  const callback = debounce(() => userMod($zone), 300);
  stream.addEventListener('message', e => {
    if (!e.data) return;
    const parser = new DOMParser();
    const doc = parser.parseFromString(e.data, 'text/html');
    const html = $('<output>').append($(doc.body).children());

    html.find('.mz-section').each(function () {
      const prev = $(`#${this.id}`);
      if (prev.length) prev.replaceWith($(this));
      else $zone.append($(this).clone());
    });
    callback();
  });
  stream.onerror = () => stream.close();
}

function loadZone() {
  $zone.html('').removeClass('none');
  $('#main-wrap').addClass('full-screen-force');
  streamLoad();
  scrollTo('.mod-zone');
}
function unloadZone() {
  source?.close();
  $zone.addClass('none');
  $('#main-wrap').removeClass('full-screen-force');
  scrollTo('#top');
}
function reloadZone() {
  streamLoad();
}

// Sections that are still loading, or that replaced the element while its request was pending,
// may predate the change that was just made
function reloadIfStale(el: Element) {
  if ($zone.hasClass('none')) return;
  if (source?.readyState !== EventSource.CLOSED || !el.isConnected) reloadZone();
}

function actionFailed(err: unknown) {
  return `Action failed${err instanceof Response ? `: ${err.status} ${err.statusText}` : ''}`;
}

// An expired session is redirected to the signup page, without a failure status
function checkActions(html: string): string {
  if (!html.includes('id="mz_actions"')) throw new Error('Unexpected response');
  return html;
}

function setActionPending(v: boolean) {
  actionPending = v;
  $zone.find('form.xhr button, #mz_others tr.same .mark-alt').prop('disabled', v);
}

function scrollTo(el: string) {
  const offset = $('#inquiry').length ? -50 : 50;
  window.scrollTo(0, document.querySelector<HTMLElement>(el)!.offsetTop + offset);
}

$toggle.on('click', () => {
  if ($zone.hasClass('none')) loadZone();
  else unloadZone();
  return false;
});

const getLocationHash = (a: HTMLAnchorElement) => a.href.replace(/.+(#\w+)$/, '$1');

// Bound once, the menu is replaced on every load
for (let n = 1; n <= 9; n++)
  window.lishogi.mousetrap.bind(`${n}`, () => {
    const link = $zone.find<HTMLAnchorElement>('#mz_menu > a')[n - 1];
    if (!link || $zone.hasClass('none')) return;
    const id = getLocationHash(link);
    if (document.querySelector(id)) scrollTo(id);
  });

// All these forms replace the actions section, so only one can be pending
$zone.on('submit', 'form.xhr', function (this: HTMLFormElement) {
  if (actionPending) return false;
  setActionPending(true);
  window.lishogi.xhr
    .formToXhr(this)
    .then(res => res.text())
    .then(html => {
      $zone.find('#mz_actions').replaceWith(checkActions(html));
      userMod($zone);
      if (this.dataset.reloadZone) reloadZone();
    })
    .catch(err => alert(actionFailed(err)))
    .finally(() => setActionPending(false));
  return false;
});

function setMark($row: JQuery, title: string, on: boolean) {
  const $th = $row.closest('table').find(`th[title="${title}"]`);
  $row
    .children()
    .eq($th.index())
    .toggleClass('i', on)
    .attr('data-sort', on ? 1 : 0)
    .html(on ? $th.html() : '');
}

function userMod($zone: any): void {
  window.lishogi.pubsub.emit('content_loaded');

  $<HTMLAnchorElement>('#mz_menu > a:not(.available)').each(function (this: HTMLAnchorElement) {
    $(this).toggleClass('available', !!$(getLocationHash(this)).length);
  });
  makeReady('#mz_menu', el => {
    $(el)
      .find('a')
      .each(function (i) {
        $(this).prepend(`<i>${i + 1}</i>`);
      });
  });

  makeReady('form.fide_title select', el => {
    $(el).on('change', () => {
      $(el).parent('form').trigger('submit');
    });
  });

  makeReady('#mz_others', el => {
    $(el).height($(el).height()!);
    $(el)
      .find('.mark-alt')
      .on('click', function (this: HTMLButtonElement) {
        const $row = $(this).closest('tr');
        const sameUser = $row.hasClass('same');
        if ((sameUser && actionPending) || !confirm('Close alt account?')) return;
        const href = $(this).attr('href')!;
        const isAlt = href.endsWith('/true');
        if (sameUser) setActionPending(true);
        else this.disabled = true;
        window.lishogi.xhr
          .text('POST', href)
          .then(html => {
            checkActions(html);
            setMark($row, 'Alt', isAlt);
            if (isAlt) {
              setMark($row, 'Closed', true);
              $(this).remove();
            } else $(this).attr('href', href.replace(/false$/, 'true'));
            if (sameUser) {
              $zone.find('#mz_actions').replaceWith(html);
              userMod($zone);
            }
            reloadIfStale($row[0]);
          })
          .catch(err => window.lishogi.announce({ msg: actionFailed(err) }))
          .finally(() => {
            if (sameUser) setActionPending(false);
            else this.disabled = false;
          });
      });
  });
  makeReady('#mz_others table', el => {
    tablesort(el, { descending: true });
  });
  makeReady('#mz_identification .spy_filter', el => {
    $(el)
      .find('.button')
      .on('click', function (this: HTMLButtonElement) {
        const $row = $(this).closest('tr');
        const href = $(this).attr('href')!;
        const isBan = href.includes('/ban/true/');
        this.disabled = true;
        window.lishogi.xhr
          .json('POST', href)
          .then(() => {
            $row.toggleClass('blocked', isBan);
            $(this).attr('href', href.replace(`/ban/${isBan}/`, `/ban/${!isBan}/`));
            reloadIfStale($row[0]);
          })
          .catch(err => window.lishogi.announce({ msg: actionFailed(err) }))
          .finally(() => {
            this.disabled = false;
          });
        return false;
      });
    $(el)
      .find('tr')
      .on('mouseenter', function () {
        const v = $(this).find('td:first').text();
        $('#mz_others tbody tr').each(function () {
          const tags = ($(this).attr('data-tags') || '').split(' ');
          $(this).toggleClass('none', !!v && !tags.includes(v));
        });
      });
    $(el).on('mouseleave', () => {
      $('#mz_others tbody tr').removeClass('none');
    });
  });
  makeReady(
    '#mz_identification .slist--sort',
    el => {
      tablesort(el, { descending: true });
    },
    'ready-sort',
  );
  makeReady('#mz_others .more-others', el => {
    $(el).on('click', () => {
      nbOthers = 1000;
      reloadZone();
    });
  });
}

function makeReady(selector: string, f: (el: Element) => any, cls?: string): void {
  cls = cls || 'ready';
  $zone.find(`${selector}:not(.${cls})`).each(function () {
    f($(this).addClass(cls)[0]);
  });
}

(() => {
  const cleanNumber = (i: string) => i.replace(/[^\-?0-9.]/g, '');
  const compareNumber = (a: any, b: any) => {
    a = Number.parseFloat(a);
    b = Number.parseFloat(b);

    a = isNaN(a) ? 0 : a;
    b = isNaN(b) ? 0 : b;

    return a - b;
  };

  tablesort.extend(
    'number',
    (item: any) => {
      return item.match(/^[-+]?(\d)*-?([,.]){0,1}-?(\d)+([E,e][-+][\d]+)?%?$/); // Number
    },
    (a: any, b: any) => compareNumber(cleanNumber(b), cleanNumber(a)),
  );
})();

if (location.search.startsWith('?mod')) $toggle.trigger('click');
window.lishogi.mousetrap.bind('m', () => $toggle.trigger('click'));

setupTranslator('#inquiry div.docs.reports p, .player_chats .chat');
window.lishogi.pubsub.on('content_loaded', () => {
  setupTranslator('.mz_reports .atom-text');
});
