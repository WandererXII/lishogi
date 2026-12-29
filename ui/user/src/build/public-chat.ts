import { setupTranslator } from 'i18n/translator';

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

  let lines: { key: string; el: HTMLElement }[] = [];

  // Keep the elements of known lines, so a refresh doesn't drop their translations
  const reuseLines = (grid: HTMLElement) => {
    const newLines: typeof lines = [];
    grid.querySelectorAll('.game').forEach(game => {
      const href = game.querySelector('.title')?.getAttribute('href');
      game.querySelectorAll<HTMLElement>('.line').forEach(line => {
        const key = `${href} ${line.outerHTML}`;
        const index = lines.findIndex(l => l.key === key);
        const el = index === -1 ? line : lines.splice(index, 1)[0].el;
        if (el !== line) line.replaceWith(el);
        newLines.push({ key, el });
      });
    });
    lines = newLines;
  };

  const setupGrid = (grid: HTMLElement) => {
    grid.append(button);
    grid.querySelectorAll('.chat').forEach(chat => {
      chat.scrollTop = 99999;
      chat.addEventListener('mouseenter', () => setHold(true));
      chat.addEventListener('mouseleave', () => setHold(false));
    });
    setupTranslator('#communication .text-body');
  };

  renderButton();
  const initialGrid = document.getElementById('communication')!;
  reuseLines(initialGrid);
  setupGrid(initialGrid);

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
        reuseLines(grid);
        document.getElementById('communication')!.replaceWith(grid);
        setupGrid(grid);
      })
      .catch(() => {}); // the next poll tries again
  }, 4000);
});
