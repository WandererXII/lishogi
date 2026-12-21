import { loadLishogiScript } from 'common/assets';

export function setup(): void {
  window.lishogi.pubsub.on('speech.enabled', onSpeechChange);
  onSpeechChange(window.lishogi.sound.soundSet() === 'speech');
}

function onSpeechChange(enabled: boolean) {
  if (enabled) loadLishogiScript('speech');
}

export function node(n: Tree.Node, variant: VariantKey): void {
  if (window.lishogi.modules.speech)
    window.lishogi.modules.speech({ notation: n.notation, cut: true, variant });
}
