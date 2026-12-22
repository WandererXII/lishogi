import { delegate } from 'common/delegate';
import { debounce } from 'common/timings';
import { setupTranslator } from 'i18n/translator';
// @ts-ignore
import tablesort from 'tablesort';

const toggle = document.querySelector<HTMLAnchorElement>('.mod-zone-toggle')!;
const zone = document.querySelector<HTMLElement>('.mod-zone')!;
let nbOthers = 100;
let source: EventSource | undefined;
let actionPending = false;

function streamLoad() {
  source?.close(); // an older load must not overwrite the sections of this one
  const stream = new EventSource(`${toggle.getAttribute('href')}?nbOthers=${nbOthers}`);
  source = stream;
  const callback = debounce(userMod, 300);
  stream.addEventListener('message', e => {
    if (!e.data) return;
    const parser = new DOMParser();
    const doc = parser.parseFromString(e.data, 'text/html');

    doc.querySelectorAll('.mz-section').forEach(section => {
      const prev = document.getElementById(section.id);
      if (prev) prev.replaceWith(section);
      else zone.append(section);
    });
    callback();
  });
  stream.onerror = () => stream.close();
}

function loadZone() {
  zone.innerHTML = '';
  zone.classList.remove('none');
  document.getElementById('main-wrap')!.classList.add('full-screen-force');
  streamLoad();
  scrollTo('.mod-zone');
}
function unloadZone() {
  source?.close();
  zone.classList.add('none');
  document.getElementById('main-wrap')!.classList.remove('full-screen-force');
  scrollTo('#top');
}
function reloadZone() {
  streamLoad();
}

// Sections that are still loading, or that replaced the element while its request was pending,
// may predate the change that was just made
function reloadIfStale(el: Element) {
  if (zone.classList.contains('none')) return;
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

function replaceActions(html: string) {
  const actions = zone.querySelector('#mz_actions');
  if (actions) actions.outerHTML = html;
  userMod();
}

function setActionPending(v: boolean) {
  actionPending = v;
  zone
    .querySelectorAll<HTMLButtonElement>('form.xhr button, #mz_others tr.same .mark-alt')
    .forEach(button => {
      button.disabled = v;
    });
}

function scrollTo(el: string) {
  const offset = document.getElementById('inquiry') ? -50 : 50;
  window.scrollTo(0, document.querySelector<HTMLElement>(el)!.offsetTop + offset);
}

toggle.addEventListener('click', e => {
  e.preventDefault();
  if (zone.classList.contains('none')) loadZone();
  else unloadZone();
});

const getLocationHash = (a: HTMLAnchorElement) => a.href.replace(/.+(#\w+)$/, '$1');

// Bound once, the menu is replaced on every load
for (let n = 1; n <= 9; n++)
  window.lishogi.mousetrap.bind(`${n}`, () => {
    const link = zone.querySelectorAll<HTMLAnchorElement>('#mz_menu > a')[n - 1];
    if (!link || zone.classList.contains('none')) return;
    const id = getLocationHash(link);
    if (document.querySelector(id)) scrollTo(id);
  });

// All these forms replace the actions section, so only one can be pending
delegate<HTMLFormElement>(zone, 'submit', 'form.xhr', (form, e) => {
  e.preventDefault();
  if (actionPending) return;
  setActionPending(true);
  window.lishogi.xhr
    .formToXhr(form)
    .then(res => res.text())
    .then(html => {
      replaceActions(checkActions(html));
      if (form.dataset.reloadZone) reloadZone();
    })
    .catch(err => alert(actionFailed(err)))
    .finally(() => setActionPending(false));
});

function setMark(row: HTMLTableRowElement, title: string, on: boolean) {
  const th = row.closest('table')!.querySelector<HTMLTableCellElement>(`th[title="${title}"]`)!;
  const cell = row.cells[th.cellIndex];
  cell.classList.toggle('i', on);
  cell.dataset.sort = on ? '1' : '0';
  cell.innerHTML = on ? th.innerHTML : '';
}

function userMod(): void {
  window.lishogi.pubsub.emit('content_loaded');

  document.querySelectorAll<HTMLAnchorElement>('#mz_menu > a:not(.available)').forEach(link => {
    link.classList.toggle('available', !!document.querySelector(getLocationHash(link)));
  });
  makeReady('#mz_menu', el => {
    el.querySelectorAll('a').forEach((link, i) => {
      link.insertAdjacentHTML('afterbegin', `<i>${i + 1}</i>`);
    });
  });

  makeReady<HTMLSelectElement>('form.fide_title select', el => {
    el.addEventListener('change', () => el.form!.submit());
  });

  makeReady('#mz_others', el => {
    el.style.height = getComputedStyle(el).height;
    el.querySelectorAll<HTMLButtonElement>('.mark-alt').forEach(button => {
      button.addEventListener('click', () => {
        const row = button.closest('tr')!;
        const sameUser = row.classList.contains('same');
        if ((sameUser && actionPending) || !confirm('Close alt account?')) return;
        const href = button.getAttribute('href')!;
        const isAlt = href.endsWith('/true');
        if (sameUser) setActionPending(true);
        else button.disabled = true;
        window.lishogi.xhr
          .text('POST', href)
          .then(html => {
            checkActions(html);
            setMark(row, 'Alt', isAlt);
            if (isAlt) {
              setMark(row, 'Closed', true);
              button.remove();
            } else button.setAttribute('href', href.replace(/false$/, 'true'));
            if (sameUser) replaceActions(html);
            reloadIfStale(row);
          })
          .catch(err => window.lishogi.announce({ msg: actionFailed(err) }))
          .finally(() => {
            if (sameUser) setActionPending(false);
            else button.disabled = false;
          });
      });
    });
  });
  makeReady('#mz_others table', el => {
    tablesort(el, { descending: true });
  });
  makeReady('#mz_identification .spy_filter', el => {
    el.querySelectorAll<HTMLButtonElement>('.button').forEach(button => {
      button.addEventListener('click', () => {
        const row = button.closest('tr')!;
        const href = button.getAttribute('href')!;
        const isBan = href.includes('/ban/true/');
        button.disabled = true;
        window.lishogi.xhr
          .json('POST', href)
          .then(() => {
            row.classList.toggle('blocked', isBan);
            button.setAttribute('href', href.replace(`/ban/${isBan}/`, `/ban/${!isBan}/`));
            reloadIfStale(row);
          })
          .catch(err => window.lishogi.announce({ msg: actionFailed(err) }))
          .finally(() => {
            button.disabled = false;
          });
      });
    });
    const filterOthers = (tag?: string | null) =>
      document.querySelectorAll<HTMLElement>('#mz_others tbody tr').forEach(row => {
        const tags = (row.dataset.tags || '').split(' ');
        row.classList.toggle('none', !!tag && !tags.includes(tag));
      });
    el.querySelectorAll('tr').forEach(row => {
      row.addEventListener('mouseenter', () => filterOthers(row.querySelector('td')?.textContent));
    });
    el.addEventListener('mouseleave', () => filterOthers());
  });
  makeReady(
    '#mz_identification .slist--sort',
    el => {
      tablesort(el, { descending: true });
    },
    'ready-sort',
  );
  makeReady('#mz_others .more-others', el => {
    el.addEventListener('click', () => {
      nbOthers = 1000;
      reloadZone();
    });
  });
}

function makeReady<E extends HTMLElement = HTMLElement>(
  selector: string,
  f: (el: E) => void,
  cls = 'ready',
): void {
  zone.querySelectorAll<E>(`${selector}:not(.${cls})`).forEach(el => {
    el.classList.add(cls);
    f(el);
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

if (location.search.startsWith('?mod')) toggle.click();
window.lishogi.mousetrap.bind('m', () => toggle.click());

setupTranslator('#inquiry div.docs.reports p, .player_chats .chat');
window.lishogi.pubsub.on('content_loaded', () => {
  setupTranslator('.mz_reports .atom-text');
});
