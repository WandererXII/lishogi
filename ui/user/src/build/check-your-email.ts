window.lishogi.ready.then(() => {
  const email = document.querySelector<HTMLInputElement>('#new-email')!;
  const checkEmail = () => {
    email.setCustomValidity(email.value === email.dataset.current ? email.dataset.error! : '');
  };
  checkEmail();
  email.addEventListener('input', checkEmail);
});
