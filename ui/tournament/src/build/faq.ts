window.lishogi.ready.then(() => {
  const allButtons = document.querySelectorAll<HTMLElement>('.format-button');
  const allFaq = document.querySelectorAll('.body > div');

  const select = (key: string) => {
    allButtons.forEach(el => {
      const selected = el.dataset.key === key;
      el.classList.toggle('selected', selected);
      if (selected) el.setAttribute('aria-current', 'page');
      else el.removeAttribute('aria-current');
    });
    allFaq.forEach(faqEl => {
      faqEl.classList.toggle('none', !faqEl.classList.contains(key));
    });
  };

  allButtons.forEach((el: HTMLElement) => {
    el.addEventListener('click', e => {
      e.preventDefault();
      const key = el.dataset.key || '';
      select(key);

      const url = new URL(window.location.href);
      if (url.searchParams.get('format') === key) return;
      url.searchParams.set('format', key);
      history.pushState(null, '', url.toString());
    });
  });

  window.addEventListener('popstate', () => {
    const key = new URL(window.location.href).searchParams.get('format');
    const fallback = allButtons[0]?.dataset.key;
    const valid = Array.from(allButtons).some(el => el.dataset.key === key);
    select((valid ? key : fallback) || '');
  });
});
