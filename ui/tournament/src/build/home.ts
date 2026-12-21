window.lishogi.ready.then(() => {
  // so that we can get infinite looking marquee
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  document.querySelectorAll('.tour-winners').forEach(el => {
    el.innerHTML += el.innerHTML;
  });
});
