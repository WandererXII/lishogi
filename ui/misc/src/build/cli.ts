import { loadCssPath, loadLishogiScript } from 'common/assets';
import { modalJs } from 'common/modal';
import { escapeHtml } from 'common/string';

function main(opts: { $wrap: JQuery; toggle: () => void }): void {
  const $input = opts.$wrap.find<HTMLInputElement>('input');
  function submit(query: string) {
    $input.val('').trigger('blur');
    execute(query);
    $('body').hasClass('clinput') && opts.toggle();
  }
  window.lishogi
    .userAutocomplete($input[0], {
      tag: 'a',
      focus: true,
      friend: true,
      onSelect: user => submit(user.name),
      onEnter: submit,
    })
    .then(() => {
      $input.on('blur', e => {
        if (e.target !== document.activeElement) {
          $('body').hasClass('clinput') && opts.toggle();
        }
      });
    });
}

function execute(q: string) {
  if (!q) return;
  if (q[0] == '/') return command(q.replace(/\//g, ''));
  else location.href = `/@/${q}`;
}

function command(q: string) {
  const parts = q.split(' ');
  const exec = parts[0];

  const is = (commands: string) => commands.split(' ').includes(exec);

  if (is('tv follow') && parts[1]) location.href = `/@/${parts[1]}/tv`;
  else if (is('tv')) location.href = '/tv';
  else if (is('play challenge match') && parts[1]) location.href = `/?user=${parts[1]}#friend`;
  else if (is('light dark transp')) getDasher(dasher => dasher.subs.background.set(exec));
  else if (is('stream') && parts[1]) location.href = `/streamer/${parts[1]}`;
  else if (is('help')) help();
  else alert(`Unknown command: "${q}". Type /help for the list of commands`);
}

function commandHelp(aliases: string, args: string, desc: string) {
  return `<div class="command"><div>${aliases
    .split(' ')
    .map(a => `<p>${a} ${escapeHtml(args)}</p>`)
    .join('')}</div> <span>${desc}<span></div>`;
}

function help() {
  loadCssPath('misc.clinput.help');
  modalJs({
    class: 'clinput-help',
    content: `<h3>Commands</h3>
    ${commandHelp('/tv /follow', ' <user>', 'Watch someone play')}
    ${commandHelp('/play /challenge /match', ' <user>', 'Challenge someone to play')}
    ${commandHelp('/light /dark /transp', '', 'Change the background theme')}
    ${commandHelp('/stream', '<user>', 'Watch someone stream')}
    <h3>Global hotkeys</h3>
    ${commandHelp('s', '', 'Search for a user')}
    ${commandHelp('/', '', 'Type a command')}
    ${commandHelp('c', '', 'Focus the chat input')}
    ${commandHelp('esc', '', 'Close modals like this one')}`,
  });
}

function getDasher(cb: (dasher: any) => void) {
  loadLishogiScript('dasher').then(() => {
    window.lishogi.modules.dasher!().then(cb);
  });
}

window.lishogi.registerModule(__bundlename__, main);
