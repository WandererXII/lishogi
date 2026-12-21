window.lishogi.ready.then(() => {
  let autoRefreshEnabled = true;
  let autoRefreshOnHold = false;

  const $button = $('<a id="auto_refresh" class="button">Auto refresh</a>').on('click', () => {
    autoRefreshEnabled = !autoRefreshEnabled;
    renderButton();
  });

  const renderButton = () => {
    $button.toggleClass('active', autoRefreshEnabled).toggleClass('hold', autoRefreshOnHold);
  };

  const setHold = (v: boolean) => {
    autoRefreshOnHold = v;
    renderButton();
  };

  const canRefresh = () =>
    autoRefreshEnabled && !autoRefreshOnHold && document.visibilityState !== 'hidden';

  const scrollChats = () => {
    $('#communication .chat').each(function () {
      this.scrollTop = 99999;
    });
  };

  renderButton();
  $('#communication').append($button);
  scrollChats();

  $('#comm-wrap')
    .on('mouseenter', '.chat', () => setHold(true))
    .on('mouseleave', '.chat', () => setHold(false));

  setInterval(() => {
    if (!canRefresh()) return;

    // Reload only the chat grid portions of the page
    window.lishogi.xhr
      .text('GET', '/mod/public-chat')
      .then(html => {
        const grid = new DOMParser()
          .parseFromString(html, 'text/html')
          .getElementById('communication');
        // A chat may be hovered by now, and an expired session gets another page
        if (!grid || !canRefresh()) return;
        $(grid).append($button);
        $('#communication').replaceWith(grid);
        scrollChats();
      })
      .catch(() => {}); // the next poll tries again
  }, 4000);
});
