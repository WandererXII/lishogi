import { escapeHtml } from 'common/string';
import { pubsub } from './pubsub';

let timeout: Timeout | undefined;
const kill = () => {
  if (timeout) clearTimeout(timeout);
  timeout = undefined;
  document.querySelectorAll('.flash').forEach(el => {
    el.remove();
  });
};

// server announcements (with a date, or {} to cancel) stay until their date
let serverTimeout: Timeout | undefined;
const killServer = () => {
  if (serverTimeout) clearTimeout(serverTimeout);
  serverTimeout = undefined;
  document.getElementById('server-announce')?.remove();
};
const serverAnnounce = (d: LishogiAnnouncement): void => {
  killServer();
  if (!d.msg || !d.date) return;
  document.body.insertAdjacentHTML(
    'afterbegin',
    `<div id="server-announce" class="announce">${escapeHtml(d.msg)}<time class="timeago" datetime="${escapeHtml(d.date)}"></time><div class="actions"><a class="close">X</a></div></div>`,
  );
  document.querySelector('#server-announce .close')?.addEventListener('click', killServer);
  serverTimeout = setTimeout(killServer, new Date(d.date).getTime() - Date.now());
  pubsub.emit('content_loaded');
};

export const announce = (d: LishogiAnnouncement): void => {
  if (!d) return;
  if (d.date || !d.msg) {
    serverAnnounce(d);
    return;
  }
  kill();
  document.body.insertAdjacentHTML(
    'beforeend',
    `<div class="flash flash-${d.tpe || 'failure'}">
      <div class="flash__content">
        ${escapeHtml(d.msg)}
      </div>
    </div>`,
  );
  timeout = setTimeout(kill, 6000);
  pubsub.emit('content_loaded');
};
