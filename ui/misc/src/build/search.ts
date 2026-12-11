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

  function userChoices(row: HTMLElement) {
    const options = [new Option('', '')];
    const isSelected = (
      row: HTMLElement,
      rowClassName: string,
      user: string,
      dataKey: string,
    ): boolean => {
      // not .data(), it converts types
      const player = $form.attr(`data-${dataKey}`);
      return row.classList.contains(rowClassName) && !!player && user == player;
    };
    getUsernames().forEach(user => {
      const selected =
        isSelected(row, 'winner', user, 'req-winner') ||
        isSelected(row, 'loser', user, 'req-loser') ||
        isSelected(row, 'senteUser', user, 'req-sente') ||
        isSelected(row, 'goteUser', user, 'req-gote');
      // names come from the url, they must not be parsed as html
      options.push(new Option(user, user, selected, selected));
    });
    $(row).find('select').empty().append(options);
    $(row).toggleNone(options.length > 1);
  }

  function reloadUserChoices() {
    $userRows.each(function () {
      userChoices(this);
    });
  }
  reloadUserChoices();
  $usernames.on('input paste', reloadUserChoices);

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

  const serialize = (all = false) => {
    const sel = $form.find('input,select');
    return (all ? sel : sel.not('[type=hidden]'))
      .filter(function () {
        return !!(this as HTMLInputElement).value;
      })
      .serialize();
  };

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
