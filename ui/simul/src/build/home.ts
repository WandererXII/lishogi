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
      document.querySelector('.simul-list__content')!.innerHTML = html;
      window.lishogi.pubsub.emit('content_loaded');
    } catch (_) {}
  });
}

window.lishogi.registerModule(__bundlename__, main);
