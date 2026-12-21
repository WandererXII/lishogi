window.lishogi.ready.then(() => {
  const $form = $('.search__form');
  const $usernames = $form.find('.usernames input');
  const $userRows = $form.find('.user-row');

  function getUsernames() {
    const us: string[] = [];
    $usernames.each(function () {
      const u = ($(this).val() as string).trim();
      if (u) us.push(u);
    });
    return us;
  }

  const sameUser = (a: string, b: string) => a.trim().toLowerCase() == b.trim().toLowerCase();
  const reqKeys: Record<string, string> = {
    winner: 'req-winner',
    loser: 'req-loser',
    senteUser: 'req-sente',
    goteUser: 'req-gote',
  };

  function userChoices(row: HTMLElement, first: boolean) {
    const options = [new Option('', '')];
    const $select = $(row).find('select');
    const key = Object.keys(reqKeys).find(c => row.classList.contains(c));
    // not .data(), it converts types
    const chosen = (first ? key && $form.attr(`data-${reqKeys[key]}`) : $select.val()) || '';
    let picked = false;
    getUsernames().forEach(user => {
      const selected = !picked && !!chosen && sameUser(user, chosen as string);
      if (selected) picked = true;
      // names come from the url, they must not be parsed as html
      options.push(new Option(user, user, selected, selected));
    });
    $select.empty().append(options);
    $(row).toggleNone(options.length > 1);
  }

  function reloadUserChoices(first: boolean) {
    $userRows.each(function () {
      userChoices(this, first);
    });
  }
  reloadUserChoices(true);
  $usernames.on('input paste', () => reloadUserChoices(false));

  const toggleAiLevel = () => {
    $form.find('.opponent select').each(function () {
      const isAi = $(this).val() == 1;
      // hidden fields must not filter, disabled ones are neither serialized nor submitted
      $form.find('.aiLevel').toggleNone(isAi);
      $form.find('.aiLevel select').prop('disabled', !isAi);
      $form.find('.opponentName').toggleNone(!isAi);
      $form.find('.opponentName input').not('[type=hidden]').prop('disabled', isAi);
    });
  };

  const serialize = () =>
    $form
      .find('input,select')
      .not('[type=hidden]')
      .filter(function () {
        return !!(this as HTMLInputElement).value;
      })
      .serialize();

  // before the hidden fields are disabled: it has to match the current results
  const serialized = serialize();

  toggleAiLevel();
  $form.find('.opponent select').on('change', toggleAiLevel);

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

  $form.on('submit', () => {
    const newSerialized = serialize();

    // browser doesn't submit the form again, avoid being stuck with spinner
    if (serialized == newSerialized) {
      result.scrollIntoView({
        behavior: 'smooth',
        block: 'start',
      });
      $form.addClass('searching');
      setTimeout(() => {
        $form.removeClass('searching');
      }, 500);
    } else {
      $form
        .find('input,select')
        .filter(function () {
          return !(this as HTMLInputElement).value;
        })
        .attr('disabled', 'disabled');
      $form.addClass('searching');
    }
  });
});
