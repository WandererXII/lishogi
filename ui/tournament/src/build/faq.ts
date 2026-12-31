window.lishogi.ready.then(() => {
  const inputs = Array.from(
    document.querySelectorAll<HTMLInputElement>('.format-selector input[name="format"]'),
  );
  const allFaq = document.querySelectorAll('.body > div');

  const select = (key: string) => {
    inputs.forEach(el => {
      el.checked = el.value === key;
    });
    allFaq.forEach(faqEl => {
      faqEl.classList.toggle('none', !faqEl.classList.contains(key));
    });
  };

  inputs.forEach(el => {
    el.addEventListener('change', () => {
      const key = el.value;
      select(key);

      const url = new URL(window.location.href);
      if (url.searchParams.get('format') === key) return;
      url.searchParams.set('format', key);
      history.pushState(null, '', url.toString());
    });
  });

  window.addEventListener('popstate', () => {
    const key = new URL(window.location.href).searchParams.get('format');
    const valid = inputs.some(el => el.value === key);
    select((valid ? key : inputs[0]?.value) || '');
  });
});
