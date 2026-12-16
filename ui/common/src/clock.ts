// Everything in seconds

export function clockShow(
  lim: number,
  byo: number | undefined,
  inc: number | undefined,
  per: number | undefined,
): string {
  byo = byo || 0;
  inc = inc || 0;
  per = per || 1;

  const base: string = inc ? `${limitString(lim)}+${inc}` : limitString(lim);
  if (byo) {
    const perStr = per > 1 ? `(${per}x)` : '';
    return `${base}|${byo}${perStr}`;
  } else return inc ? base : `${base}|0`;
}

export function clockEstimateSeconds(
  lim: number,
  byo: number | undefined,
  inc: number | undefined,
  per: number | undefined,
): number {
  byo = byo || 0;
  inc = inc || 0;
  per = per || 1;

  return lim + 60 * inc + 25 * per * byo;
}

function limitString(lim: number): string {
  if (lim % 60 === 0) return (lim / 60).toString();
  else if (lim === 15) return '¼';
  else if (lim === 30) return '½';
  else if (lim === 45) return '¾';
  else if (lim === 90) return '1.5';
  else return (lim / 60).toFixed(2);
}

const countdowns = new WeakSet<Element>();

export function startCountdown(el: Element, seconds: number): void {
  if (!Number.isFinite(seconds) || countdowns.has(el)) return;
  countdowns.add(el);
  const target = Date.now() + seconds * 1000;

  function tick() {
    const remaining = target - Date.now();
    const total = Math.max(0, Math.round(remaining / 1000));
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor(total / 60) % 60;
    const seconds = total % 60;

    if (hours > 72) el.textContent = new Date(target).toLocaleString();
    else el.textContent = `${hours ? `${hours}:${pad(minutes)}` : minutes}:${pad(seconds)}`;

    if (remaining > 0 && el.isConnected) setTimeout(tick, 1000);
    else countdowns.delete(el);
  }

  tick();
}

function pad(value: number): string {
  return String(value).padStart(2, '0');
}
