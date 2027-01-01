import { wsConnect } from 'common/ws';

function main(): void {
  wsConnect('/socket/v5', false, {
    params: { flag: 'simul' },
  });

  let requested = 0;
  let shown = 0;
  window.lishogi.pubsub.on('socket.in.reload', async () => {
    const id = ++requested;
    try {
      const rsp = await fetch('/simul/reload');
      if (!rsp.ok) return;
      const html = await rsp.text();
      if (id < shown) return;
      shown = id;
      update(new DOMParser().parseFromString(html, 'text/html'));
      window.lishogi.pubsub.emit('content_loaded');
    } catch (_) {}
  });
}

function update(fresh: Document): void {
  replace(fresh, '.simul-list__current');

  // pages loaded by infinite scroll have to stay, so only add the newly finished simuls
  const rowSel = '.simul-list__finished .paginated';
  const rows = Array.from(document.querySelectorAll<HTMLElement>(rowSel));
  if (!rows.length) {
    replace(fresh, '.simul-list__finished');
    return;
  }
  const known = new Set(rows.map(row => row.dataset.dedup));
  const added = Array.from(fresh.querySelectorAll<HTMLElement>(rowSel)).filter(
    row => !known.has(row.dataset.dedup),
  );
  rows[0].before(...added);
}

function replace(fresh: Document, sel: string): void {
  const from = fresh.querySelector(sel);
  if (from) document.querySelector(sel)?.replaceWith(from);
}

window.lishogi.registerModule(__bundlename__, main);
