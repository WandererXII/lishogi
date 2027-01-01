import { i18n } from 'i18n';
import type SimulCtrl from './ctrl';

// the side panel is server-rendered: bring its time row up to date once the simul starts or ends
export function updateSide({ data, opts }: SimulCtrl): void {
  const date = data.finishedAt || data.startedAt;
  if (!date) return;
  opts.side.querySelector('.side-meta__edit')?.remove();

  let row = opts.side.querySelector('.simul__when');
  if (!row) {
    row = document.createElement('div');
    row.className = 'simul__when';
    opts.side.querySelector('.side-meta__info > div')?.after(row);
  }
  const label = document.createElement('dt');
  label.textContent = data.finishedAt ? i18n('finished') : i18n('simulStartedAt');
  const time = document.createElement('time');
  time.className = data.finishedAt ? 'timeago abs' : 'timeago';
  time.setAttribute('datetime', new Date(date).toISOString());
  const value = document.createElement('dd');
  value.append(time);
  row.replaceChildren(label, value);
  window.lishogi.pubsub.emit('content_loaded');
}
