import QRCode from 'qrcode';

window.lishogi.ready.then(() => {
  const issuer = encodeURIComponent(window.location.host); // lishogi.org
  const user = document.body.dataset.user;
  const secret = document.querySelector<HTMLInputElement>('input[name=secret]')!.value;

  QRCode.toCanvas(
    document.getElementById('qrcode'),
    `otpauth://totp/${issuer}:${user}?secret=${secret}&issuer=${issuer}`,
    {
      width: 320,
    },
  );
});
