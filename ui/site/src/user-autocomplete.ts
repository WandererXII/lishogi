import { flagUrl, loadCssPath, loadVendorScript } from 'common/assets';
import { ddloaderHtml } from 'common/spinner';
import { escapeHtml } from 'common/string';
import { i18n } from 'i18n';
import { pubsub } from './pubsub';
import { json } from './xhr';

interface Player extends LightUserOnline {
  countryCode?: string;
}

declare const autoComplete: new (options: {
  selector: () => HTMLInputElement;
  data: { src: () => Player[] };
  searchEngine: (query: string, player: Player) => string;
  resultsList: { maxResults: number; noResults: boolean; element: (list: HTMLElement) => void };
  resultItem: { id: string };
  events: {
    input: {
      input: () => void;
      blur: () => void;
      keydown: (event: KeyboardEvent) => void;
      selection: (event: CustomEvent<{ selection: { value: Player } }>) => void;
    };
  };
}) => {
  list: HTMLElement;
  cursor: number;
  isOpen: boolean;
  start(query: string): void;
  open(): void;
  close(): void;
  next(): void;
  previous(): void;
  select(index: number): void;
};

let instance = 0;

export async function userAutocomplete(
  input: HTMLInputElement,
  opts: UserCompleteOpts,
): Promise<void> {
  loadCssPath('misc.autocomplete');
  await loadVendorScript('autocomplete.js', 'autoComplete.min.js');
  if (!input.isConnected) return;

  const focused = document.activeElement === input;
  let request: AbortController | undefined;
  let players: Player[] = [];
  let pendingEnter = false;
  input.autocomplete = 'off';
  const complete = new autoComplete({
    selector: () => input,
    data: { src: () => players },
    // The server already filters and ranks the results.
    searchEngine: (_, player) => suggestion(player, opts.tag),
    resultsList: {
      maxResults: 10,
      noResults: true,
      element(list) {
        if (!players.length) list.innerHTML = `<div class="empty">${i18n('noPlayerFound')}</div>`;
        pubsub.emit('content_loaded');
      },
    },
    resultItem: { id: `player-result-${++instance}` },
    events: {
      input: {
        input: search,
        blur: close,
        keydown(e) {
          if (e.isComposing) return;
          if (e.key === 'Tab' && (e.shiftKey || e.ctrlKey || e.altKey || e.metaKey)) return;
          if (e.key === 'Enter' || e.key === 'Tab') {
            if (complete.isOpen && complete.cursor >= 0) {
              e.preventDefault();
              complete.select(complete.cursor);
            } else if (e.key === 'Enter' && opts.selectExactOnEnter && complete.isOpen) {
              e.preventDefault();
              pendingEnter = true;
              selectExact();
            } else if (e.key === 'Enter' && opts.onEnter) {
              e.preventDefault();
              close();
              const value = input.value.trim();
              if (value) opts.onEnter(value);
            }
          } else if (complete.isOpen) {
            if (e.key === 'Escape') close();
            else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
              e.preventDefault();
              if (e.key === 'ArrowDown') complete.next();
              else complete.previous();
            }
          }
        },
        selection(e) {
          const user = e.detail.selection.value;
          input.value = user.name;
          opts.onSelect?.(user);
        },
      },
    },
  });

  function close() {
    pendingEnter = false;
    request?.abort();
    complete.close();
  }

  function selectExact() {
    const id = input.value.trim().toLowerCase();
    const user = players.find(player => player.id === id);
    if (!user) return false;
    close();
    input.value = user.name;
    opts.onSelect?.(user);
    return true;
  }

  async function search() {
    close();
    players = [];
    const term = input.value.trim();
    if (!/^[a-z0-9][\w-]{2,29}$/i.test(term)) return;
    request = new AbortController();
    const { signal } = request;
    complete.cursor = -1;
    complete.list.innerHTML = ddloaderHtml;
    complete.open();
    try {
      const { result } = await json<{ result: Player[] }>(
        'GET',
        '/api/player/autocomplete',
        { url: { term, friend: opts.friend ? 1 : 0, tour: opts.tour, object: 1 } },
        { cache: 'default', signal },
      );
      if (signal.aborted || !input.isConnected) return;
      players = result;
      if (pendingEnter && selectExact()) return;
      complete.start(term);
    } catch {
      if (!signal.aborted) close();
    }
  }

  // Wrapping can blur the input. Restore focus before listening so we search only once.
  if (focused || opts.focus) input.focus();
  input.addEventListener('focus', search);
  if (document.activeElement === input) search();
}

function suggestion(user: Player, tag: 'a' | 'span' = 'span'): string {
  const name = escapeHtml(user.name);
  return `<${tag} class="ulpt user-link${user.online ? ' online' : ''}" ${tag === 'a' ? '' : 'data-'}href="/@/${name}">
    <i class="line${user.patron ? ' patron' : ''}"></i>
    ${user.title === 'BOT' ? '<span class="bot-tag">BOT </span>' : ''}
    ${name}
    ${user.countryCode ? `<img class="flag" src="${escapeHtml(flagUrl(user.countryCode))}" alt="">` : ''}
  </${tag}>`;
}
