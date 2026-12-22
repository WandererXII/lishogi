window.lishogi.ready.then(() => {
  const input = document.querySelector<HTMLInputElement>('.mod-confirm form.search input')!;
  input.addEventListener('paste', () => {
    setTimeout(() => input.form!.submit(), 50);
  });
  input.setSelectionRange(input.value.length, input.value.length);
});
