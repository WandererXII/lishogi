type Field = HTMLInputElement | HTMLSelectElement;

window.lishogi.ready.then(() => {
  const form = document.querySelector<HTMLFormElement>('.search__form')!;
  const usernames = form.querySelectorAll<HTMLInputElement>('.usernames input');

  function getUsernames() {
    return Array.from(usernames, input => input.value.trim()).filter(u => u);
  }

  const sameUser = (a: string, b: string) => a.trim().toLowerCase() == b.trim().toLowerCase();
  const reqKeys: Record<string, string> = {
    winner: 'req-winner',
    loser: 'req-loser',
    senteUser: 'req-sente',
    goteUser: 'req-gote',
  };

  function userChoices(row: Element, first: boolean) {
    const options = [new Option('', '')];
    const select = row.querySelector('select')!;
    const key = Object.keys(reqKeys).find(c => row.classList.contains(c));
    const chosen = (first ? key && form.getAttribute(`data-${reqKeys[key]}`) : select.value) || '';
    let picked = false;
    getUsernames().forEach(user => {
      const selected = !picked && !!chosen && sameUser(user, chosen);
      if (selected) picked = true;
      // names come from the url, they must not be parsed as html
      options.push(new Option(user, user, selected, selected));
    });
    select.innerHTML = '';
    select.append(...options);
    row.classList.toggle('none', options.length <= 1);
  }

  function reloadUserChoices(first: boolean) {
    form.querySelectorAll('.user-row').forEach(row => {
      userChoices(row, first);
    });
  }
  reloadUserChoices(true);
  usernames.forEach(input => {
    input.addEventListener('input', () => reloadUserChoices(false));
  });

  const opponent = form.querySelector<HTMLSelectElement>('.opponent select')!;
  const toggleFields = (selector: string, show: boolean) => {
    form.querySelectorAll(selector).forEach(row => {
      row.classList.toggle('none', !show);
      // hidden fields must not filter, disabled ones are neither serialized nor submitted
      row.querySelectorAll<Field>('select, input:not([type=hidden])').forEach(field => {
        field.disabled = !show;
      });
    });
  };
  const toggleAiLevel = () => {
    const isAi = opponent.value === '1';
    toggleFields('.aiLevel', isAi);
    toggleFields('.opponentName', !isAi);
  };

  const fields = () => Array.from(form.querySelectorAll<Field>('input, select'));

  const serialize = () => {
    const params = new URLSearchParams();
    fields().forEach(field => {
      if (!field.name || !field.value || field.disabled || field.type === 'hidden') return;
      if (field instanceof HTMLInputElement && field.type === 'checkbox' && !field.checked) return;
      params.append(field.name, field.value);
    });
    return params.toString();
  };

  // before the hidden fields are disabled: it has to match the current results
  const serialized = serialize();

  toggleAiLevel();
  opponent.addEventListener('change', toggleAiLevel);

  const result = document.querySelector('.search__result')!;
  const rows = result.querySelectorAll('.search__rows');

  result.querySelectorAll('a.permalink').forEach(el => {
    el.setAttribute('href', `${(el.getAttribute('href') || '').split('?')[0]}?${serialized}`);
  });

  rows.forEach(row => {
    const nextLink = row.querySelector<HTMLAnchorElement>('.pager a');
    if (!nextLink) return;

    const currentHref = nextLink.href;
    nextLink.href = currentHref + (currentHref.includes('?') ? '&' : '?') + serialized;

    const infScroll = new window.InfiniteScroll(row, {
      path: '.pager a',
      append: '.search__rows .paginated',
      history: false,
      hideNav: '.pager',
    });

    infScroll.on('append', () => {
      window.lishogi.pubsub.emit('content_loaded');
    });
  });

  form.addEventListener('submit', () => {
    const newSerialized = serialize();

    // browser doesn't submit the form again, avoid being stuck with spinner
    if (serialized == newSerialized) {
      result.scrollIntoView({
        behavior: 'smooth',
        block: 'start',
      });
      form.classList.add('searching');
      setTimeout(() => {
        form.classList.remove('searching');
      }, 500);
    } else {
      fields().forEach(field => {
        if (!field.value) field.disabled = true;
      });
      form.classList.add('searching');
    }
  });
});
