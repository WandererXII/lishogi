import { loadCssPath, loadLishogiScript } from 'common/assets';
import { modalJs } from 'common/modal';
import { escapeHtml } from 'common/string';
import { i18n, i18nFormat } from 'i18n';

function main(opts: { input: HTMLInputElement; toggle: () => void }): void {
  const { input, toggle } = opts;
  const closeIfOpen = () => {
    if (document.body.classList.contains('clinput')) toggle();
  };
  function submit(query: string) {
    input.value = '';
    input.blur();
    execute(query);
    closeIfOpen();
  }
  window.lishogi
    .userAutocomplete(input, {
      tag: 'a',
      focus: true,
      friend: true,
      onSelect: user => submit(user.name),
      onEnter: submit,
    })
    .then(() => {
      input.addEventListener('blur', () => {
        if (input !== document.activeElement) closeIfOpen();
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
  else alert(i18nFormat('unknownCommandX', q));
}

function commandHelp(aliases: string, args: string, desc: string) {
  return `<div class="command"><div>${aliases
    .split(' ')
    .map(a => `<p>${a} ${escapeHtml(args)}</p>`)
    .join('')}</div> <span>${escapeHtml(desc)}<span></div>`;
}

function help() {
  loadCssPath('misc.clinput.help');
  modalJs({
    class: 'clinput-help',
    content: `<h3>${escapeHtml(i18n('cliCommands'))}</h3>
    ${commandHelp('/tv /follow', ' <user>', i18n('watchSomeonePlay'))}
    ${commandHelp('/play /challenge /match', ' <user>', i18n('challengeSomeone'))}
    ${commandHelp('/light /dark /transp', '', i18n('changeBackgroundTheme'))}
    ${commandHelp('/stream', '<user>', i18n('watchSomeoneStream'))}
    <h3>${escapeHtml(i18n('globalHotkeys'))}</h3>
    ${commandHelp('s', '', i18n('searchForUser'))}
    ${commandHelp('/', '', i18n('typeACommand'))}
    ${commandHelp('c', '', i18n('focusChatInput'))}
    ${commandHelp('esc', '', i18n('closeModals'))}`,
  });
}

function getDasher(cb: (dasher: any) => void) {
  loadLishogiScript('dasher').then(() => {
    window.lishogi.modules.dasher!().then(cb);
  });
}

window.lishogi.registerModule(__bundlename__, main);
