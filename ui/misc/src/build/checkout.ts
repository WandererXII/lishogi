import { ddloaderHtml } from 'common/spinner';

window.lishogi.ready.then(() => {
  const $checkout = $('div.plan_checkout');
  const lifetimeCents = Number.parseInt($checkout.data('lifetime-cents'));
  const min = 100;
  const max = 100 * 100000;

  if (location.hash === '#onetime') $('#freq_onetime').trigger('click');
  if (location.hash === '#lifetime') $('#freq_lifetime').trigger('click');

  const getFreq = () => {
    return $checkout.find('group.freq input:checked').val();
  };

  // Other is selected but no amount specified
  // happens with backward button
  if (!$checkout.find('.amount_choice group.amount input:checked').data('amount'))
    $checkout.find('#plan_1000').trigger('click');

  const selectAmountGroup = () => {
    const freq = getFreq();
    $checkout.find('.amount_fixed').toggle(freq == 'lifetime');
    $checkout.find('.amount_choice').toggle(freq != 'lifetime');
  };
  selectAmountGroup();

  $checkout.find('group.freq input').on('change', selectAmountGroup);

  $checkout.find('group.amount .other label').on('click', function () {
    const raw = prompt($(this).attr('title'));
    let amount: number;
    try {
      amount = Number.parseFloat(raw!.replace(',', '.').replace(/[^0-9.]/gim, ''));
    } catch (_e) {
      return false;
    }
    let cents = Math.round(amount * 100);
    if (!cents) {
      $(this).text($(this).data('trans-other'));
      $checkout.find('#plan_1000').trigger('click');
      return false;
    }
    if (cents < min) cents = min;
    else if (cents > max) cents = max;
    const usd = `$${cents / 100}`;
    $(this).text(usd);
    $(this).siblings('input').data('amount', cents);

    return true;
  });

  const $policy = $('.confirm-policy input');
  const policyOk = () => !$policy.length || $policy.is(':checked');
  const syncPolicy = () => {
    const ok = policyOk();
    $('.service button').toggleClass('disabled', !ok).prop('disabled', !ok);
  };
  syncPolicy();

  $checkout.find('button.paypal').on('click', () => {
    if (!policyOk()) return;
    const freq = getFreq();
    let cents: number;
    if (freq == 'lifetime') {
      cents = lifetimeCents;
    } else {
      cents = Number.parseInt($checkout.find('group.amount input:checked').data('amount'));
    }
    if (!cents || cents < min || cents > max) return;
    const amount = cents / 100;
    const $form = $checkout.find(`form.paypal_checkout.${getFreq()}`);
    $form.find('input.amount').val(amount);
    $form.trigger('submit');
    $('.service button').hide();
    $checkout.find('.service').html(ddloaderHtml);
  });

  $policy.on('change', syncPolicy);
});
