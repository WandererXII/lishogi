import { renderMoveOrDrop as enRender } from '../english';
import { renderMoveOrDrop as jpRender } from '../japanese';

function main(opts: LishogiSpeech): void {
  // western engine and USI notations (prefs.notation 3 and 5): squares like 7f, 12a
  const engine = ['3', '5'].includes(document.body.dataset.notation || '');
  window.lishogi.sound.say(
    {
      en: opts.notation ? enRender(opts.notation, opts.variant, engine) : 'Game start',
      // undefined (English speech) for the western-style notations: western, Kawasaki, engine, USI
      ja: opts.notation ? jpRender(opts.notation) : '開始',
    },
    opts.cut,
  );
}

window.lishogi.registerModule(__bundlename__, main);
