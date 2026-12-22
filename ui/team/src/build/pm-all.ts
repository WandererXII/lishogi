window.lishogi.ready.then(() => {
  const message = document.querySelector<HTMLTextAreaElement>('#form3-message')!;
  document.querySelectorAll<HTMLElement>('.copy-url-button').forEach(button => {
    button.addEventListener('click', () => {
      const separator = /\S$/.test(message.value) ? '\n' : '';
      message.value += `${separator}${button.dataset.copyurl}\n`;
    });
  });
});
