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
    replaceSections(e.data);
    callback();
  });
  stream.onerror = () => stream.close();
}

function replaceSections(html: string) {
  const doc = new DOMParser().parseFromString(html, 'text/html');
  doc.querySelectorAll<HTMLElement>('.mz-section').forEach(section => {
    const prev = document.getElementById(section.id);
    if (!prev) {
      zone.append(section);
      return;
    }
    section.querySelectorAll<HTMLDetailsElement>('details[id]').forEach(el => {
      el.open = !!prev.querySelector<HTMLDetailsElement>(`#${el.id}`)?.open;
    });
    const draft = prev.querySelector('textarea');
    const focused = !!draft && draft === document.activeElement;
    if (draft?.value) section.querySelector('.mz-note-form')?.replaceWith(draft.form!);
    prev.replaceWith(section);
    if (focused) section.querySelector('textarea')?.focus();
  });
}

function loadZone() {
  zone.innerHTML = '';
  zone.classList.remove('none');
  toggle.classList.add('active');
  streamLoad();
  showZoneTop();
}
function unloadZone() {
  source?.close();
  showZoneTop();
  zone.classList.add('none');
  toggle.classList.remove('active');
}
// Only scrolls when the zone starts above the viewport
function showZoneTop() {
  if (zone.getBoundingClientRect().top < 0) zone.scrollIntoView();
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
  replaceSections(html);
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

toggle.addEventListener('click', e => {
  e.preventDefault();
  if (zone.classList.contains('none')) loadZone();
  else unloadZone();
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
      checkActions(html);
      form.reset();
      replaceActions(html);
      if (form.dataset.reloadZone || source?.readyState !== EventSource.CLOSED) reloadZone();
    })
    .catch(async err => {
      const reason = err instanceof Response && err.status === 400 && (await err.text());
      alert(reason || actionFailed(err));
    })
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

  makeReady<HTMLSelectElement>('form.fide_title select', el => {
    el.addEventListener('change', () => el.form!.submit());
  });

  makeReady('#mz_others', el => {
    const table = el.querySelector<HTMLElement>('.mz-table')!;
    table.style.minHeight = getComputedStyle(table).height;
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

setupTranslator('#communication .text-body');
window.lishogi.pubsub.on('content_loaded', () => {
  setupTranslator('#mz_reports .atom-text');
});
