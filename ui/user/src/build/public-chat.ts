window.lishogi.ready.then(() => {
  let autoRefreshEnabled = true;
  let autoRefreshOnHold = false;

  const button = document.createElement('a');
  button.id = 'auto_refresh';
  button.className = 'button';
  button.textContent = 'Auto refresh';
  button.addEventListener('click', () => {
    autoRefreshEnabled = !autoRefreshEnabled;
    renderButton();
  });

  const renderButton = () => {
    button.classList.toggle('active', autoRefreshEnabled);
    button.classList.toggle('hold', autoRefreshOnHold);
  };

  const setHold = (v: boolean) => {
    autoRefreshOnHold = v;
    renderButton();
  };

  const canRefresh = () =>
    autoRefreshEnabled && !autoRefreshOnHold && document.visibilityState !== 'hidden';

  const setupGrid = (grid: HTMLElement) => {
    grid.append(button);
    grid.querySelectorAll('.chat').forEach(chat => {
      chat.scrollTop = 99999;
      chat.addEventListener('mouseenter', () => setHold(true));
      chat.addEventListener('mouseleave', () => setHold(false));
    });
  };

  renderButton();
  setupGrid(document.getElementById('communication')!);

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
        document.getElementById('communication')!.replaceWith(grid);
        setupGrid(grid);
      })
      .catch(() => {}); // the next poll tries again
  }, 4000);
});
