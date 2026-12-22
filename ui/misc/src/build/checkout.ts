import { ddloaderHtml } from 'common/spinner';

window.lishogi.ready.then(() => {
  const checkout = document.querySelector<HTMLElement>('div.plan_checkout');
  if (!checkout) return;

  const lifetimeCents = Number.parseInt(checkout.dataset.lifetimeCents!);
  const min = 100;
  const max = 100 * 100000;

  const clickOn = (id: string) => document.getElementById(id)?.click();

  if (location.hash === '#onetime') clickOn('freq_onetime');
  if (location.hash === '#lifetime') clickOn('freq_lifetime');

  const getFreq = () => checkout.querySelector<HTMLInputElement>('group.freq input:checked')?.value;
  const getAmount = () =>
    checkout.querySelector<HTMLInputElement>('.amount_choice group.amount input:checked')?.dataset
      .amount;

  // Other is selected but no amount specified
  // happens with backward button
  if (!getAmount()) clickOn('plan_1000');

  const selectAmountGroup = () => {
    const isLifetime = getFreq() === 'lifetime';
    checkout.querySelector('.amount_fixed')!.classList.toggle('none', !isLifetime);
    checkout.querySelector('.amount_choice')!.classList.toggle('none', isLifetime);
  };
  selectAmountGroup();

  checkout.querySelectorAll('group.freq input').forEach(input => {
    input.addEventListener('change', selectAmountGroup);
  });

  const otherLabel = checkout.querySelector<HTMLElement>('group.amount .other label')!;
  otherLabel.addEventListener('click', e => {
    const raw = prompt(otherLabel.title);
    if (raw === null) {
      e.preventDefault();
      return;
    }
    const amount = Number.parseFloat(raw.replace(',', '.').replace(/[^0-9.]/gim, ''));
    let cents = Math.round(amount * 100);
    if (!cents) {
      e.preventDefault();
      otherLabel.textContent = otherLabel.dataset.transOther!;
      clickOn('plan_1000');
      return;
    }
    if (cents < min) cents = min;
    else if (cents > max) cents = max;
    otherLabel.textContent = `$${cents / 100}`;
    checkout.querySelector<HTMLInputElement>('#plan_other')!.dataset.amount = `${cents}`;
  });

  const policy = document.querySelector<HTMLInputElement>('.confirm-policy input');
  const policyOk = () => !policy || policy.checked;
  const syncPolicy = () => {
    const ok = policyOk();
    const button = checkout.querySelector<HTMLButtonElement>('.service button');
    if (!button) return;
    button.classList.toggle('disabled', !ok);
    button.disabled = !ok;
  };
  syncPolicy();

  checkout.querySelector('button.paypal')!.addEventListener('click', () => {
    if (!policyOk()) return;
    const freq = getFreq();
    const cents = freq === 'lifetime' ? lifetimeCents : Number.parseInt(getAmount()!);
    if (!cents || cents < min || cents > max) return;
    const form = checkout.querySelector<HTMLFormElement>(`form.paypal_checkout.${freq}`)!;
    form.querySelector<HTMLInputElement>('input.amount')!.value = `${cents / 100}`;
    form.submit();
    checkout.querySelector('.service')!.innerHTML = ddloaderHtml;
  });

  policy?.addEventListener('change', syncPolicy);
});
