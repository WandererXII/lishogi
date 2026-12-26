// Everything in seconds, except renderTime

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

export function renderTime(centis: number, forceHours: boolean): string {
  const hrs = Math.floor(centis / 360_000);
  const mins = Math.floor(centis / 6000) % 60;
  const secs = Math.floor(centis / 100) % 60;
  return `${hrs > 0 || forceHours ? `${pad(hrs)}:` : ''}${pad(mins)}:${pad(secs)}`;
}

// 45s, 12m, 3h 20m, 2d 4h
export function compactDuration(seconds: number): string {
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes}m`;
  if (minutes < 24 * 60) return joinUnits(Math.floor(minutes / 60), 'h', minutes % 60, 'm');
  const hours = Math.round(seconds / 3600);
  return joinUnits(Math.floor(hours / 24), 'd', hours % 24, 'h');
}

function joinUnits(big: number, bigUnit: string, small: number, smallUnit: string): string {
  return `${big}${bigUnit}${small ? ` ${small}${smallUnit}` : ''}`;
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
