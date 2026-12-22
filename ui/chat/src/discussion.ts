import { icons } from 'common/icons';
import * as enhance from 'common/rich-text';
import { capitalize } from 'common/string';
import { i18n, i18nFormat, i18nFormatCapitalized, i18nVdomPlural } from 'i18n';
import { colorName } from 'shogi/color-name';
import { h, thunk, type VNode, type VNodeData } from 'snabbdom';
import type { ChatCtrl, Line } from './interfaces';
import { lineAction as modLineAction } from './moderation';
import { presetView } from './preset';
import * as spam from './spam';
import { userLink } from './util';
import { flag } from './xhr';

export default function (ctrl: ChatCtrl): Array<VNode | undefined> {
  if (!ctrl.vm.enabled) return [];

  const scrollCb = (vnode: VNode) => {
    const el = vnode.elm as HTMLElement;
    if (ctrl.data.lines.length > 5) {
      const autoScroll =
        el.scrollTop === 0 || el.scrollTop > el.scrollHeight - el.clientHeight - 100;
      if (autoScroll) {
        el.scrollTop = el.scrollHeight;
        // Allow time for images/rich components to calculate height before enforcing scroll
        setTimeout(() => {
          el.scrollTop = el.scrollHeight;
        }, 300);
      }
    }
  };

  const mod = ctrl.moderation();

  const vnodes = [
    h(
      `ol.mchat__messages.chat-v-${ctrl.data.domVersion}`,
      {
        attrs: {
          role: 'log',
          'aria-live': 'polite',
          'aria-atomic': 'false',
        },
        on: {
          // Event delegation done cleanly via vanilla JS instead of jQuery
          click: (e: MouseEvent) => {
            const target = e.target as HTMLElement;
            const jumpBtn = target.closest('a.jump');
            const modBtn = target.closest('.mod');
            const flagBtn = target.closest('.flag');

            if (jumpBtn) {
              window.lishogi.pubsub.emit('jump', jumpBtn.getAttribute('data-ply'));
            } else if (mod && modBtn?.parentNode) {
              mod.open(modBtn.parentNode as HTMLElement);
            } else if (flagBtn?.parentNode) {
              report(ctrl, flagBtn.parentNode as HTMLElement);
            }
          },
        },
        hook: {
          insert: scrollCb,
          postpatch: (_, vnode) => scrollCb(vnode),
        },
      },
      selectLines(ctrl).map(line => renderLine(ctrl, line)),
    ),
    renderInput(ctrl),
  ];

  // presets are only offered while the input is usable
  const presets = ctrl.canPost() ? presetView(ctrl.preset) : undefined;
  if (presets) vnodes.push(presets);

  return vnodes;
}

function renderInput(ctrl: ChatCtrl): VNode | undefined {
  if (!ctrl.vm.writeable) return;

  if ((ctrl.data.loginRequired && !ctrl.data.userId) || ctrl.data.restricted) {
    return h('input.mchat__say', {
      attrs: {
        placeholder: i18n('loginToChat'),
        disabled: true,
      },
    });
  }

  let placeholder: string;
  if (ctrl.vm.timeout) placeholder = i18n('youHaveBeenTimedOut');
  else if (ctrl.opts.blind) placeholder = i18n('chat');
  else if (ctrl.opts.spectatorNote) placeholder = i18n('playersCannotSeeMessagesDuringGame');
  else placeholder = i18n('talkInChat');

  return h('input.mchat__say', {
    attrs: {
      placeholder,
      autocomplete: 'off',
      maxlength: ctrl.data.maxLineLength,
      disabled: ctrl.vm.timeout || !ctrl.vm.writeable,
    },
    hook: {
      insert(vnode) {
        setupHooks(ctrl, vnode.elm as HTMLInputElement);
      },
    },
  });
}

const setupHooks = (ctrl: ChatCtrl, chatEl: HTMLInputElement) => {
  const storage = window.lishogi.tempStorage.make('chatInput');
  const savedVal = storage.get();

  if (savedVal) {
    chatEl.value = savedVal;
    storage.remove();
    chatEl.focus();
  }

  chatEl.addEventListener('keydown', (e: KeyboardEvent) => {
    // IME confirmation can report Enter even while composition is still active.
    if (e.isComposing || e.keyCode === 229) return;

    if (e.key === 'Enter') {
      e.preventDefault();
      const txt = chatEl.value.trim();

      if (txt === '') {
        const kbdInput = document.querySelector('.keyboard-move input') as HTMLElement;
        if (kbdInput) kbdInput.focus();
      } else {
        spam.report(txt);
        if (spam.hasTeamUrl(txt)) {
          alert(i18n('noTeamAdsInChat'));
        } else {
          ctrl.post(txt);
        }
        chatEl.value = '';
        storage.remove();
      }
    } else {
      chatEl.removeAttribute('placeholder');
      // Delay storage save by one tick to allow input value update
      setTimeout(() => storage.set(chatEl.value), 0);
    }
  });

  window.lishogi.mousetrap.bind('c', () => {
    chatEl.focus();
    return false;
  });

  // Ensure clicks remove chat focus
  const mouchEvents = ['touchstart', 'mousedown'] as const;

  const mouchListener = (e: MouseEvent | TouchEvent) => {
    if (e instanceof MouseEvent) {
      if (!e.shiftKey && e.buttons !== 2 && e.button !== 2) chatEl.blur();
    } else {
      chatEl.blur();
    }
  };

  chatEl.addEventListener('focus', () => {
    mouchEvents.forEach(event => {
      document.body.addEventListener(event, mouchListener, {
        passive: true,
        capture: true,
      });
    });
  });

  chatEl.addEventListener('blur', () => {
    mouchEvents.forEach(event => {
      document.body.removeEventListener(event, mouchListener, { capture: true });
    });
  });
};

function lineFromNonPlayer(ctrl: ChatCtrl, line: Line): boolean {
  const lineUsersId = line.u?.toLowerCase();
  return (
    line.u !== 'lishogi' &&
    ctrl.opts.players?.sente !== lineUsersId &&
    ctrl.opts.players?.gote !== lineUsersId
  );
}

function selectLines(ctrl: ChatCtrl): Array<Line> {
  const ls: Array<Line> = [];
  ctrl.data.lines.forEach(line => {
    if (
      !line.d &&
      (!line.r || (line.u || '').toLowerCase() === ctrl.data.userId) &&
      !spam.skip(line.t) &&
      (!ctrl.opts.playerFilter || !lineFromNonPlayer(ctrl, line))
    ) {
      ls.push(line);
    }
  });
  return ls;
}

const updateText = (parseMoves: boolean) => (oldVnode: VNode, vnode: VNode) => {
  if ((vnode.data as VNodeData).lishogiChat !== (oldVnode.data as VNodeData).lishogiChat) {
    (vnode.elm as HTMLElement).innerHTML = enhance.enhance(
      (vnode.data as any).lishogiChat,
      parseMoves,
    );
  }
};

function renderText(t: string, parseMoves: boolean, system: boolean) {
  const [timestamp, text] = system ? separateTimestamp(t) : ['', t];
  const maybeTranslated = system ? translateMessage(text) : text;
  const attrs: VNodeData['attrs'] = timestamp ? { title: timestamp } : {};

  if (enhance.isMoreThanText(text)) {
    const hook = updateText(parseMoves);
    return h('t', {
      attrs,
      lishogiChat: maybeTranslated,
      hook: {
        create: hook,
        update: hook,
      },
    } as any);
  }

  return h('t', { attrs }, maybeTranslated);
}

function separateTimestamp(str: string): [string, string] {
  const match = str.match(/\[(.*?)\]/);
  return match ? [match[1], str.replace(/^\[.*?\]\s?/, '')] : ['', str];
}

function translateMessage(t: string): string {
  const parts = t.split(':');
  const prefix = parts[0];

  if (prefix !== 'key') return t;

  const trans = parts[1];
  // lowercase: lines stored before the fix contain 'Sente'/'Gote'
  const color = parts[2]?.toLowerCase() as Color;
  const handicap = parts[3] === 'true';

  switch (trans) {
    case 'takebackPropositionAccepted':
      return i18n('takebackPropositionAccepted');
    case 'takebackPropositionSent':
      return i18n('takebackPropositionSent');
    case 'takebackPropositionCanceled':
      return i18n('takebackPropositionCanceled');
    case 'takebackPropositionDeclined':
      return i18n('takebackPropositionDeclined');
    case 'rematchOfferAccepted':
      return i18n('rematchOfferAccepted');
    case 'rematchOfferCanceled':
      return i18n('rematchOfferCanceled');
    case 'rematchOfferDeclined':
      return i18n('rematchOfferDeclined');
    case 'rematchOfferSent':
      return i18n('rematchOfferSent');
    case 'drawOfferAccepted':
      return i18n('drawOfferAccepted');
    case 'xOffersDraw':
      return i18nFormatCapitalized('xOffersDraw', colorName(color, handicap));
    case 'drawOfferCanceled':
      return i18n('drawOfferCanceled');
    case 'xDeclinesDraw':
      return i18nFormatCapitalized('xDeclinesDraw', colorName(color, handicap));
    case 'adjournmentOfferAccepted':
      return i18n('adjournmentOfferAccepted');
    case 'xOffersAdjournment':
      return i18nFormatCapitalized('xOffersAdjournment', colorName(color, handicap));
    case 'adjournmentOfferCanceled':
      return i18n('adjournmentOfferCanceled');
    case 'xDeclinesAdjournment':
      return i18nFormatCapitalized('xDeclinesAdjournment', colorName(color, handicap));
    case 'adjournmentOfferSent':
      return i18n('adjournmentOfferSent');
    case 'gameResumed':
      return i18n('gameResumed');
    case 'xOffersResumption':
      return i18nFormatCapitalized('xOffersResumption', colorName(color, handicap));
    case 'resumptionOfferCanceled':
      return i18n('resumptionOfferCanceled');
    case 'xDeclinesResumption':
      return i18nFormatCapitalized('xDeclinesResumption', colorName(color, handicap));
    case 'gameAborted':
      return i18n('gameAborted');
    case 'xGetsMoreTime':
      return i18nFormatCapitalized('xGetsMoreTime', colorName(color, handicap));
    case 'xGetsNbMoreSeconds': {
      // parts[4]: number of seconds
      const seconds = Number.parseInt(parts[4]);
      return Number.isNaN(seconds)
        ? i18nFormatCapitalized('xGetsMoreTime', colorName(color, handicap))
        : capitalize(
            i18nVdomPlural('xGetsNbMoreSeconds', seconds, colorName(color, handicap), seconds).join(
              '',
            ),
          );
    }
    case 'lishogiHasBeenUpdated':
      return i18n('lishogiHasBeenUpdated');
    case 'xPlayedIllegalMove':
      return i18nFormat('xPlayedIllegalMove', colorName(color, handicap));
    // playban warnings: parts[2] is the username
    case 'playbanWarningAbort':
      return i18nFormat('playbanWarningAbort', parts[2]);
    case 'playbanWarningNoStart':
      return i18nFormat('playbanWarningNoStart', parts[2]);
    case 'playbanWarningRageQuit':
      return i18nFormat('playbanWarningRageQuit', parts[2]);
    case 'playbanWarningSitting':
      return i18nFormat('playbanWarningSitting', parts[2]);
    case 'playbanWarningSandbag':
      return i18nFormat('playbanWarningSandbag', parts[2]);
    default:
      console.warn('Unhandled translation', t);
      return i18n(trans as any);
  }
}

function report(ctrl: ChatCtrl, line: HTMLElement) {
  const userA = line.querySelector('a.user-link') as HTMLAnchorElement;
  const tNode = line.querySelector('t') as HTMLElement;

  if (!userA || !tNode) return;

  const text = tNode.textContent;
  const userId = userA.href.split('/')[4];
  if (userId && confirm(`${i18nFormat('reportXToModerators', userId)}\n\n"${text}"`)) {
    flag(ctrl.data.resourceId, userId, text).catch(() => alert(i18n('error.unknown')));
  }
}

function renderLine(ctrl: ChatCtrl, line: Line) {
  const system = line.u === 'lishogi';
  const textNode = renderText(line.t, ctrl.opts.parseMoves, system);

  if (system) return h('li.system', textNode);

  if (line.c) {
    return h('li.player', [h('span.color', colorName(line.c, !!ctrl.opts.handicap)), textNode]);
  }

  const userNode = thunk('a', line.u, userLink, [line.u]);
  const lineUsersId = line.u?.toLowerCase();
  const othersLine = !!ctrl.data.userId && !!lineUsersId && ctrl.data.userId !== lineUsersId;
  const mod = ctrl.moderation();

  return h(
    'li',
    ctrl.opts.withColorTags
      ? {
          attrs: {
            style: `border-color:${userIdToHexColor(lineUsersId)}`,
          },
        }
      : {
          class: {
            'color-icon': true,
            me: ctrl.data.userId === lineUsersId, // Fixed property mapping
            sente: ctrl.opts.players?.sente === lineUsersId,
            gote: ctrl.opts.players?.gote === lineUsersId,
          },
        },
    mod?.permissions().timeout
      ? [lineUsersId ? modLineAction() : null, userNode, textNode]
      : [
          // local mods (study, team, simul, tournament) keep the report flag
          mod && othersLine && !mod.permissions().localProtected?.includes(lineUsersId!)
            ? modLineAction()
            : null,
          othersLine
            ? h('i.flag', {
                attrs: {
                  'data-icon': icons.warning,
                  title: i18nFormat('reportXToModerators', line.u),
                },
              })
            : null,
          userNode,
          textNode,
        ],
  );
}

function userIdToHexColor(userId: string | undefined): string {
  const id = userId || '';
  let hash = 0;
  for (let i = 0; i < id.length; i++) {
    hash = id.charCodeAt(i) + ((hash << 5) - hash);
  }

  // Ensure positive bitwise operation
  const color = ((hash & 0x00ffffff) >>> 0).toString(16).padStart(6, '0');
  return `#${color}`;
}
