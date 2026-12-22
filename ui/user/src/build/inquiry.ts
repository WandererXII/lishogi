window.lishogi.ready.then(() => {
  const inquiry = document.getElementById('inquiry');
  if (!inquiry) return;

  inquiry.querySelectorAll('.notes').forEach(notes => {
    notes.addEventListener('mouseenter', () => notes.querySelector('textarea')?.focus());
  });
  inquiry.querySelector('.costello')?.addEventListener('click', () => {
    inquiry.classList.toggle('hidden');
    document.body.classList.toggle('no-inquiry');
  });

  const nextStore = window.lishogi.storage.makeBoolean('inquiry-auto-next');

  const switcher = inquiry.querySelector<HTMLInputElement>('.switcher input');
  const setAutoNext = (v: boolean) => {
    inquiry.querySelectorAll<HTMLInputElement>('input.auto-next').forEach(input => {
      input.value = v ? '1' : '0';
    });
  };

  if (!nextStore.get()) {
    if (switcher) switcher.checked = false;
    setAutoNext(false);
  }

  switcher?.addEventListener('change', () => {
    nextStore.set(switcher.checked);
    setAutoNext(switcher.checked);
  });
});
