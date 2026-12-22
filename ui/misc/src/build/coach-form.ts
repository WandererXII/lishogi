import { initCoverImageUpload } from '../image-upload';

window.lishogi.ready.then(() => {
  const editor = document.querySelector('.coach-edit')!;

  const langInput = document.getElementById('form3-languages') as HTMLInputElement;
  if (langInput) {
    const whitelistJson = langInput.getAttribute('data-all');
    const whitelist = whitelistJson ? (JSON.parse(whitelistJson) as Tagify.TagData[]) : undefined;
    new window.Tagify(langInput, {
      maxTags: 10,
      whitelist,
      enforceWhitelist: true,
      dropdown: {
        enabled: 1,
      },
    });
  }

  let modified = false;
  setTimeout(() => {
    editor.querySelectorAll('input, textarea, select').forEach(el => {
      for (const event of ['input', 'paste', 'change', 'keyup'])
        el.addEventListener(event, () => {
          modified = true;
        });
    });
  }, 0);
  setTimeout(() => {
    editor.querySelector('form')?.addEventListener('submit', () => {
      modified = false;
    });
  }, 0);

  window.addEventListener('beforeunload', e => {
    if (!modified) return;
    e.preventDefault();
  });

  initCoverImageUpload('#form3-picturePath');
});
