import { type Prop, prop } from 'common/common';
import { icons } from 'common/icons';
import { bind, dataIcon, flagImage, type MaybeVNodes } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { titleNameToId } from '../util';
import type {
  StudyCtrl,
  StudyData,
  StudyMember,
  StudyMemberMap,
  StudyMembersCtrl,
  ToolTab,
} from './interfaces';
import { makeCtrl as inviteFormCtrl } from './invite-form';
import type { NotifCtrl } from './notif';

interface Opts {
  initDict: StudyMemberMap;
  myId: string | null;
  ownerId: string;
  send: Socket.Send;
  tab: Prop<ToolTab>;
  notif: NotifCtrl;
  onBecomingContributor(): void;
  adminMember: boolean;
  redraw(): void;
}

function memberActivity(onIdle: () => void) {
  let timeout: Timeout;
  const schedule = () => {
    if (timeout) clearTimeout(timeout);
    timeout = setTimeout(onIdle, 300);
  };
  schedule();
  return schedule;
}

export function ctrl(opts: Opts): StudyMembersCtrl {
  const dict = prop<StudyMemberMap>(opts.initDict);
  const active: { [id: string]: () => void } = {};
  let online: { [id: string]: boolean } = {};
  let spectatorIds: string[] = [];
  const max = 30;

  // a changed role doesn't move anyone
  const rank = (m: StudyMember): number =>
    m.user.id === opts.ownerId ? 0 : m.user.id === opts.myId ? 1 : 2;

  function owner() {
    return dict()[opts.ownerId];
  }

  function isOwner() {
    return opts.myId === opts.ownerId;
  }

  function isOwnerOrAdmin() {
    return isOwner() || (opts.adminMember && canContribute());
  }

  function myMember() {
    return opts.myId ? dict()[opts.myId] : null;
  }

  function canContribute(): boolean {
    const m = myMember();
    return !!m && m.role === 'w';
  }

  const inviteForm = inviteFormCtrl(opts.send, dict, () => opts.tab('members'), opts.redraw);

  function setActive(id: string) {
    if (opts.tab() !== 'members') return;
    if (active[id]) active[id]();
    else
      active[id] = memberActivity(() => {
        delete active[id];
        opts.redraw();
      });
    opts.redraw();
  }

  function updateOnline() {
    online = {};
    const members: StudyMemberMap = dict();
    spectatorIds.forEach(id => {
      if (members[id]) online[id] = true;
    });
    if (opts.tab() === 'members') opts.redraw();
  }

  return {
    dict,
    myId: opts.myId,
    inviteForm,
    update(members: StudyMemberMap) {
      const wasViewer = myMember() && !canContribute();
      const wasContrib = myMember() && canContribute();
      dict(members);
      if (wasViewer && canContribute()) {
        opts.onBecomingContributor();
        opts.notif.set({
          text: i18n('study:youAreNowAContributor'),
          duration: 3000,
        });
      } else if (wasContrib && !canContribute())
        opts.notif.set({
          text: i18n('study:youAreNowASpectator'),
          duration: 3000,
        });
      updateOnline();
    },
    setActive,
    isActive(id: string) {
      return !!active[id];
    },
    owner,
    myMember,
    isOwner,
    isOwnerOrAdmin,
    canContribute,
    max,
    setRole(id: string, role) {
      setActive(id);
      opts.send('setRole', {
        userId: id,
        role,
      });
    },
    kick(id: string) {
      opts.send('kick', id);
    },
    leave() {
      opts.send('leave');
    },
    ordered() {
      const d = dict();
      return Object.keys(d)
        .map(id => d[id])
        .sort((a, b) => rank(a) - rank(b) || a.user.id.localeCompare(b.user.id));
    },
    size() {
      return Object.keys(dict()).length;
    },
    setSpectators(usernames?: string[]) {
      const names = usernames || [];
      this.inviteForm.setSpectators(names);
      spectatorIds = names.map(titleNameToId);
      updateOnline();
    },
    isOnline(userId: string) {
      return online[userId];
    },
  };
}

function isPostGameStudyPlayer(data: StudyData, userId: string): boolean {
  return (
    data.postGameStudy?.players.sente.userId === userId ||
    data.postGameStudy?.players.gote.userId === userId
  );
}

export function view(ctrl: StudyCtrl): VNode {
  const members = ctrl.members;
  const isOwner = members.isOwner();
  const canInvite =
    members.isOwnerOrAdmin() ||
    (ctrl.data.postGameStudy?.withOpponent && isPostGameStudyPlayer(ctrl.data, members.myId));

  function username(member: StudyMember) {
    const u = member.user;
    return h(
      'span.user-link.ulpt',
      {
        attrs: { 'data-href': `/@/${u.name}` },
      },
      [u.name, u.countryCode ? flagImage(u.countryCode) : undefined],
    );
  }

  const canManage = (id: string) =>
    id !== members.myId &&
    (isOwner || (canInvite && id !== ctrl.data.ownerId && !isPostGameStudyPlayer(ctrl.data, id)));

  function roleButton(member: StudyMember, role: 'r' | 'w', name: string): VNode {
    const id = member.user.id;
    const active = member.role === role;
    return h(
      'button',
      {
        class: { active },
        attrs: { type: 'button', 'aria-pressed': `${active}` },
        hook: bind(
          'click',
          () => {
            if (members.dict()[id]?.role !== role) members.setRole(id, role);
          },
          ctrl.redraw,
        ),
      },
      name,
    );
  }

  function memberConfig(member: StudyMember): MaybeVNodes {
    const id = member.user.id;
    if (canManage(id))
      return [
        h('div.roles', { key: 'roles' }, [
          roleButton(member, 'r', i18n('study:spectator')),
          roleButton(member, 'w', i18n('study:contributor')),
        ]),
        h('button.kick', {
          key: 'kick',
          attrs: { ...dataIcon(icons.cancel), type: 'button', title: i18n('study:kick') },
          hook: bind('click', () => members.kick(id), ctrl.redraw),
        }),
      ];
    const role =
      id === ctrl.data.ownerId
        ? i18n('study:owner')
        : member.role === 'w'
          ? i18n('study:contributor')
          : i18n('study:spectator');
    return [
      h('span.role', { key: 'role' }, role),
      !isOwner && id === members.myId
        ? h(
            'button.leave.text',
            {
              key: 'leave',
              attrs: { ...dataIcon(icons.exit), type: 'button' },
              hook: bind('click', members.leave, ctrl.redraw),
            },
            i18n('study:leaveTheStudy'),
          )
        : undefined,
    ];
  }

  const ordered = members.ordered();

  return h(
    'div.study__members',
    {
      hook: {
        insert: _ => {
          window.lishogi.pubsub.emit('content_loaded');
          window.lishogi.pubsub.emit('chat.resize');
        },
      },
    },
    [
      h('div.study__members__title', [
        h('h2', i18n('study:members')),
        canInvite && ordered.length < members.max
          ? h(
              'button.study__members__add.text',
              {
                attrs: { ...dataIcon(icons.createNew), type: 'button' },
                hook: bind('click', members.inviteForm.toggle, ctrl.redraw),
              },
              i18n('study:addMembers'),
            )
          : null,
      ]),
      ...ordered.map((member: StudyMember) => {
        const id = member.user.id;
        const online = members.isOnline(id);
        return h('div.member', { key: id, class: { online, active: members.isActive(id) } }, [
          h('span.status', { attrs: online ? { title: i18n('online') } : {} }),
          username(member),
          h('div.config', memberConfig(member)),
        ]);
      }),
      ctrl.data.admin && !members.isOwnerOrAdmin()
        ? h(
            'form.admin',
            {
              attrs: {
                method: 'post',
                action: `/study/${ctrl.data.id}/admin`,
              },
            },
            [
              h(
                'button.button.button-red.button-thin',
                {
                  attrs: { type: 'submit' },
                },
                'Enter as admin',
              ),
            ],
          )
        : null,
    ],
  );
}
