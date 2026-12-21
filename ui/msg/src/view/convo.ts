import { icons } from 'common/icons';
import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type MsgCtrl from '../ctrl';
import type { Convo } from '../interfaces';
import renderActions from './actions';
import renderInteract from './interact';
import renderMsgs from './msgs';
import { hookSelect, selectAttrs, userName } from './util';

export default function renderConvo(ctrl: MsgCtrl, convo: Convo): VNode {
  const user = convo.user;
  return h(
    'div.msg-app__convo',
    {
      key: user.id,
    },
    [
      h('div.msg-app__convo__head', [
        h('div.msg-app__convo__head__left', [
          h('span.msg-app__convo__head__back', {
            attrs: { 'data-icon': icons.left, title: i18n('back'), ...selectAttrs },
            hook: hookSelect(ctrl.showSide),
          }),
          h(
            'a.user-link.ulpt',
            {
              attrs: {
                href: `/@/${user.name}`,
                'data-user-title': user.title || '',
              },
              class: {
                online: !!user.online,
                offline: !user.online,
              },
            },
            [
              h(`i.line${user.id == 'lishogi' ? '.moderator' : user.patron ? '.patron' : ''}`),
              ...userName(user),
            ],
          ),
        ]),
        h('div.msg-app__convo__head__actions', renderActions(ctrl, convo)),
      ]),
      renderMsgs(ctrl, convo),
      h('div.msg-app__convo__reply', [
        convo.relations.out === false || convo.relations.in === false
          ? h(
              'div.msg-app__convo__reply__block.text',
              {
                attrs: { 'data-icon': icons.forbidden },
              },
              i18n('thisConversationIsBlocked'),
            )
          : convo.postable
            ? renderInteract(ctrl, user)
            : h(
                'div.msg-app__convo__reply__block.text',
                {
                  attrs: { 'data-icon': icons.forbidden },
                },
                i18nFormat('xDoesNotAcceptNewMessages', user.name),
              ),
      ]),
    ],
  );
}
