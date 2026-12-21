import { icons } from 'common/icons';
import { i18n } from 'i18n';

interface Watchers {
  users?: (string | null)[];
  nb?: number;
  anons?: number;
}

interface Crowd extends Watchers {
  watchers?: Watchers;
}

export function updateWatchers(data: Crowd): void {
  document.querySelectorAll('.chat__members').forEach(members => {
    renderLine(members.querySelector('.line.default'), data.watchers ?? data);
    members.classList.toggle('none', !members.querySelector('.line:not(.none)'));
  });
}

function renderLine(line: Element | null, data?: Watchers): void {
  if (!line) return;
  line.classList.toggle('none', !data?.nb);
  if (!data?.nb) return;

  const number = line.querySelector('.number');
  if (number) number.textContent = String(data.nb);
  const list = line.querySelector('.list');
  if (!list) return;

  const entries = (data.users ?? []).map(user => {
    const name = user?.includes(' ') ? user.split(' ')[1] : user;
    if (!name) return anonymous();
    const link = document.createElement('a');
    link.className = 'user-link ulpt';
    link.href = `/@/${name.toLowerCase()}`;
    link.textContent = name;
    return link;
  });
  if (data.anons) entries.push(anonymous(data.anons));
  if (!number && !entries.length) {
    const count = document.createElement('span');
    count.dataset.icon = icons.person;
    count.textContent = String(data.nb);
    entries.push(count);
  }
  list.textContent = '';
  entries.forEach((entry, index) => {
    if (index) list.append(', ');
    list.append(entry);
  });
}

function anonymous(count = 1): HTMLElement {
  const span = document.createElement('span');
  span.className = 'anon';
  span.textContent = i18n('anonymousUser') + (count > 1 ? ` (${count})` : '');
  return span;
}
