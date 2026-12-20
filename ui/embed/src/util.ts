// caps the width so the whole board, hands and gaps included, fits the frame height
export function resize(el: HTMLElement): void {
  el.style.maxWidth = '';
  const board = el.querySelector<HTMLElement>('.mini-board');
  if (!board?.offsetWidth || el.offsetHeight <= window.innerHeight) return;
  const wrap = board.querySelector<HTMLElement>('.sg-wrap');
  const gaps = wrap ? 2 * (Number.parseFloat(getComputedStyle(wrap).rowGap) || 0) : 0;
  const ratio = (board.offsetHeight - gaps) / board.offsetWidth;
  const available = window.innerHeight - (el.offsetHeight - board.offsetHeight) - gaps;
  el.style.maxWidth = `${Math.max(0, Math.floor(available / ratio))}px`;
}
