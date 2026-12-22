window.lishogi.ready.then(() => {
  setTimeout(() => {
    document.querySelector<HTMLButtonElement>('#oauth-authorize')!.disabled = false;
  }, 2000);
});
