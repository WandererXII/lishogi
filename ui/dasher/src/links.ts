import { icons } from 'common/icons';
import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { DasherCtrl, Mode } from './dasher';
import { view as pingView } from './ping';
import { bind } from './util';

export default function (ctrl: DasherCtrl): VNode {
  const d = ctrl.data;
  const playing = document.body.classList.contains('playing');

  function userLinks(): VNode | null {
    return d.user
      ? h('div.links', [
          h(
            'a.user-link.online.text.is-green',
            linkCfg(`/@/${d.user.name}`, d.user.patron ? icons.patron : icons.circleFull),
            i18n('profile'),
          ),

          h('a.text', linkCfg('/inbox', icons.mail), i18n('inbox')),

          h(
            'a.text',
            linkCfg(
              '/account/preferences/game-display',
              icons.gear,
              playing ? { target: '_blank' } : undefined,
            ),
            i18n('preferences:preferences'),
          ),

          h(
            'a.text',
            linkCfg(
              `/insights/${d.user.name}`,
              icons.target,
              playing ? { target: '_blank' } : undefined,
            ),
            i18n('insights:insights'),
          ),

          !d.coach ? null : h('a.text', linkCfg('/coach/edit', icons.coach), i18n('coachManager')),

          !d.streamer
            ? null
            : h('a.text', linkCfg('/streamer/edit', icons.mic), i18n('streamerManager')),

          h(
            'form.logout',
            {
              attrs: { method: 'post', action: '/logout' },
            },
            [
              h(
                'button.text',
                {
                  attrs: {
                    type: 'submit',
                    'data-icon': icons.shutdown,
                  },
                },
                i18n('logOut'),
              ),
            ],
          ),
        ])
      : null;
  }

  const langs = h('button.sub', modeCfg(ctrl, 'langs'), i18n('language'));

  const sound = h('button.sub', modeCfg(ctrl, 'sound'), i18n('sound'));

  const background = h('button.sub', modeCfg(ctrl, 'background'), i18n('background'));

  const theme = h('button.sub', modeCfg(ctrl, 'theme'), i18n('boardTheme'));

  const piece = h('button.sub', modeCfg(ctrl, 'piece'), i18n('pieceSet'));

  const notation = h('button.sub', modeCfg(ctrl, 'notation'), i18n('notationSystem'));

  const zenToggle = playing
    ? h('div.zen.selector', [
        h(
          'button.text',
          {
            attrs: {
              'data-icon': icons.correct,
              title: i18nFormat('keyboardX', 'z'),
            },
            hook: bind('click', () => window.lishogi.pubsub.emit('zen')),
          },
          i18n('preferences:zenMode'),
        ),
      ])
    : null;

  return h('div', [
    userLinks(),
    h('div.subs', [langs, sound, background, theme, piece, notation, zenToggle]),
    pingView(ctrl.ping),
  ]);
}

function linkCfg(href: string, icon: string, more: any = undefined): any {
  const cfg: any = {
    attrs: {
      href,
      'data-icon': icon,
    },
  };
  if (more) for (const i in more) cfg.attrs[i] = more[i];
  return cfg;
}

function modeCfg(ctrl: DasherCtrl, m: Mode): any {
  return {
    hook: bind('click', () => ctrl.setMode(m)),
    attrs: { 'data-icon': icons.right, 'data-mode': m },
  };
}
