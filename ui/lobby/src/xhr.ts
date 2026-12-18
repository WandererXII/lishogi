import { i18n } from 'i18n';
import type { Game, Preset, PresetOpts, Seek } from './interfaces';

export const seeks: () => Promise<Seek[]> = () => window.lishogi.xhr.json('GET', '/lobby/seeks');

export const nowPlaying: () => Promise<{ nowPlaying: Game[]; nbNowPlaying?: number }> = () =>
  window.lishogi.xhr.json('GET', '/account/now-playing');

// first message of a string, an array of messages or a form error object ({ field: [msg] })
const firstMessage = (e: unknown): string | undefined =>
  typeof e === 'string'
    ? e
    : e && typeof e === 'object'
      ? firstMessage(Object.values(e)[0])
      : undefined;

export function announceFailure(err: unknown): void {
  const show = (detail?: string) =>
    window.lishogi.announce({
      msg: `${i18n('gameWasNotCreated')}${detail && detail !== 'Game was not created' ? `: ${detail}` : ''}`,
    });
  const res = err as Response;
  if (res && typeof res.json === 'function')
    res
      .json()
      .then((body: any) => {
        const e = body?.error?.global || body?.error;
        show(firstMessage(e) || res.statusText);
      })
      .catch(() => show(res.statusText));
  else show();
}

export function setupFromPreset(preset: Preset, opts: PresetOpts): Promise<any> {
  const perf = preset.timeMode == 2 ? 'correspondence' : 'realTime';
  const rating = opts.ratings?.[perf];
  const data = {
    variant: '1',
    timeMode: preset.timeMode.toString(),
    time: preset.lim.toString(),
    byoyomi: preset.byo.toString(),
    increment: preset.inc.toString(),
    periods: preset.per.toString(),
    days: preset.days.toString(),
    mode: (opts.isAnon ? 0 : 1).toString(),
    ratingRange: rating
      ? [
          // the server rejects negative numbers; its rating floor is 400
          Math.max(rating.rating - Number.parseInt(opts.ratingDiff()), 400),
          rating.rating + Number.parseInt(opts.ratingDiff()),
        ].join('-')
      : '',
    color: 'random',
  };
  if (preset.ai) {
    return window.lishogi.xhr
      .json('POST', '/setup/ai', {
        url: {
          redirect: true,
        },
        formData: {
          ...data,
          sfen: '',
          level: preset.ai.toString(),
        },
      })
      .then(data => {
        window.lishogi.redirect(data);
      });
  } else
    return window.lishogi.xhr.json('POST', `/setup/hook/${window.lishogi.sri}`, { formData: data });
}
