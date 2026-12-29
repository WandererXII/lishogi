import notify from 'common/notification';
import throttle from 'common/throttle';
import { i18n } from 'i18n';
import type {
  Contact,
  Convo,
  LastMsg,
  Msg,
  MsgData,
  Pane,
  Search,
  SearchResult,
  Typing,
} from './interfaces';
import * as network from './network';
import { scroller } from './view/scroller';

export default class MsgCtrl {
  data: MsgData;
  search: Search = {
    input: '',
  };
  pane: Pane;
  loading = false;
  connected: () => boolean;
  msgsPerPage = 100;
  canGetMoreSince?: Date;
  typing?: Typing;
  textStore?: LishogiStorage;
  pending: Record<string, { dest: string; text: string }> = {}; // by send id, to restore it if the server refuses it
  private nav = 0; // bumped by each navigation, so late responses of older ones are ignored

  constructor(
    data: MsgData,
    readonly redraw: Redraw,
  ) {
    this.data = data;
    this.pane = data.convo ? 'convo' : 'side';
    this.connected = network.websocketHandler(this);
    if (this.data.convo) this.onLoadConvo(this.data.convo);
    window.addEventListener('focus', this.setRead);
    window.lishogi.pubsub.on('embed_loaded', () => scroller.auto());
  }

  // reload: refresh the current conversation without navigating to it
  openConvo = (userId: string, reload = false): void => {
    const nav = reload ? this.nav : ++this.nav;
    if (this.data.convo?.user.id != userId) {
      this.data.convo = undefined;
      this.loading = true;
    }
    network.loadConvo(userId).then(
      data => {
        if (nav != this.nav) return;
        this.data = data;
        this.search.result = undefined;
        if (!reload) this.search.input = '';
        this.loading = false;
        if (data.convo) {
          history.replaceState({ contact: userId }, '', `/inbox/${data.convo.user.name}`);
          this.onLoadConvo(data.convo);
          this.redraw();
        } else this.showSide();
      },
      () => {
        if (nav != this.nav) return;
        this.loading = false;
        if (!reload) alert(i18n('error.unknown'));
        if (this.data.convo) this.redraw();
        else {
          history.replaceState({}, '', '/inbox');
          this.showSide();
        }
      },
    );
    if (!reload) this.pane = 'convo';
    this.redraw();
  };

  showSide = (): void => {
    this.pane = 'side';
    this.redraw();
  };

  getMore = (): void => {
    const convo = this.data.convo;
    const since = this.canGetMoreSince;
    if (convo && since)
      network.getMore(convo.user.id, since).then(
        data => {
          if (
            !this.data.convo ||
            !data.convo ||
            data.convo.user.id != this.data.convo.user.id ||
            !data.convo.msgs[0]
          )
            return;
          if (data.convo.msgs[0].date >= this.data.convo.msgs[this.data.convo.msgs.length - 1].date)
            return;
          this.data.convo.msgs = this.data.convo.msgs.concat(data.convo.msgs);
          this.onLoadMsgs(data.convo.msgs);
          this.redraw();
        },
        () => {
          if (this.data.convo === convo && !this.canGetMoreSince) {
            alert(i18n('error.unknown'));
            this.canGetMoreSince = since;
            this.redraw();
          }
        },
      );
    this.canGetMoreSince = undefined;
    this.redraw();
  };

  private onLoadConvo = (convo: Convo) => {
    this.textStore = this.draftStore(convo.user.id);
    this.onLoadMsgs(convo.msgs);
    if (this.typing) {
      clearTimeout(this.typing.timeout);
      this.typing = undefined;
    }
    setTimeout(this.setRead, 500);
  };
  private draftStore = (userId: string): LishogiStorage =>
    window.lishogi.storage.make(`msg:area:${this.data.me.id}:${userId}`);

  private onLoadMsgs = (msgs: Msg[]) => {
    const oldFirstMsg = msgs[this.msgsPerPage - 1];
    this.canGetMoreSince = oldFirstMsg?.date;
  };

  post = (text: string): boolean => {
    if (this.data.convo) {
      const dest = this.data.convo.user.id;
      const id = Math.random().toString(36).slice(2, 10);
      if (!network.post(dest, text, id)) return false;
      this.pending[id] = { dest, text };
      const msg: LastMsg = {
        text,
        user: this.data.me.id,
        date: new Date(),
        read: true,
      };
      this.data.convo.msgs.unshift(msg);
      const contact = this.currentContact();
      if (contact) this.addMsg(msg, contact);
      else
        setTimeout(
          () =>
            network.loadContacts().then(data => {
              this.data.contacts = data.contacts;
              this.redraw();
            }),
          1000,
        );
      scroller.enable(true);
      this.redraw();
    }
    return true;
  };

  receive = (msg: LastMsg): void => {
    const contact = this.findContact(msg.user);
    this.addMsg(msg, contact);
    if (msg.user == this.data.convo?.user.id) {
      this.data.convo.msgs.unshift(msg);
      this.receiveTyping(msg.user, true);
    }
    if (contact) {
      let redrawn = false;
      if (msg.user == this.data.convo?.user.id) {
        if (document.hasFocus()) redrawn = this.setRead();
        else this.notify(contact, msg);
      }
      if (!redrawn) this.redraw();
    } else
      network.loadContacts().then(data => {
        this.data.contacts = data.contacts;
        const loaded = this.findContact(msg.user);
        if (
          loaded &&
          !(msg.user == this.data.convo?.user.id && document.hasFocus() && this.setRead())
        )
          this.notify(loaded, msg);
        this.redraw();
      });
  };

  private addMsg = (msg: LastMsg, contact?: Contact) => {
    if (contact) {
      contact.lastMsg = msg;
      this.data.contacts = [contact].concat(
        this.data.contacts.filter(c => c.user.id != contact.user.id),
      );
    }
  };

  private findContact = (userId: string): Contact | undefined =>
    this.data.contacts.find(c => c.user.id == userId);

  private currentContact = (): Contact | undefined =>
    this.data.convo && this.findContact(this.data.convo.user.id);

  private notify = (contact: Contact, msg: Msg) => {
    notify(() => `${contact.user.name}: ${msg.text}`, `pm-${contact.user.id}`);
  };

  searchInput = (q: string): void => {
    this.search.input = q;
    if (q[1])
      network.search(q).then(
        (res: SearchResult) => {
          if (this.search.input !== q) return;
          this.search.result = res;
          this.redraw();
        },
        () => {
          if (this.search.input !== q) return;
          this.search.result = undefined;
          this.redraw();
        },
      );
    else {
      this.search.result = undefined;
      this.redraw();
    }
  };

  setRead = (): boolean => {
    if (this.pane != 'convo') return false; // hidden behind the list on mobile
    const msg = this.currentContact()?.lastMsg;
    if (msg && msg.user != this.data.me.id) {
      window.lishogi.notifyApp?.setMsgRead(msg.user);
      if (msg.read) return false;
      msg.read = true;
      network.setRead(msg.user);
      this.redraw();
      return true;
    }
    return false;
  };

  delete = (): void => {
    const userId = this.data.convo?.user.id;
    const nav = this.nav;
    if (userId)
      network.del(userId).then(
        data => {
          if (nav != this.nav) this.data.contacts = data.contacts;
          else {
            this.nav++;
            this.data = data;
            this.pane = 'side';
            history.replaceState({}, '', '/inbox');
          }
          this.redraw();
        },
        () => this.actionDone(userId, nav, false),
      );
  };

  report = (): void => {
    const user = this.data.convo?.user;
    if (user) {
      const text = this.data.convo?.msgs.find(m => m.user != this.data.me.id)?.text.slice(0, 140);
      if (text)
        network.report(user.name, text).then(
          _ => alert(i18n('thanksForReport')),
          _ => alert(i18n('error.unknown')),
        );
      // no incoming message loaded to flag
      else location.href = `/report?username=${encodeURIComponent(user.name)}`;
    }
  };

  block = (): void => {
    const userId = this.data.convo?.user.id;
    const nav = this.nav;
    if (userId)
      network.block(userId).then(
        res => this.actionDone(userId, nav, res?.blocking === true),
        () => this.actionDone(userId, nav, false),
      );
  };

  unblock = (): void => {
    const userId = this.data.convo?.user.id;
    const nav = this.nav;
    if (userId)
      network.unblock(userId).then(
        res => this.actionDone(userId, nav, res?.blocking === false),
        () => this.actionDone(userId, nav, false),
      );
  };

  // the relation endpoints recover from failures and answer with the real state
  private actionDone = (userId: string, nav: number, ok: boolean) => {
    if (!ok) alert(i18n('error.unknown'));
    if (nav == this.nav) this.openConvo(userId, true);
  };

  // the server refused a message that post() already displayed: reload the real state
  receiveReject = (d: { dest: string; reason: string; id?: string }): void => {
    const refused = d.id ? this.pending[d.id] : undefined;
    if (d.id) delete this.pending[d.id];
    const current = d.dest == this.data.convo?.user.id;
    // put the refused text back, unless the user already typed something new
    if (refused) {
      const area =
        current &&
        document.querySelector<HTMLTextAreaElement>('textarea.msg-app__convo__post__text');
      if (area) {
        if (!area.value) {
          area.value = refused.text;
          area.dispatchEvent(new Event('input')); // resize and save it
        }
      } else {
        const store = this.draftStore(refused.dest);
        if (!store.get()) store.set(refused.text);
      }
    }
    if (current) {
      this.openConvo(d.dest, true);
    } else
      network.loadContacts().then(data => {
        this.data.contacts = data.contacts;
        this.redraw();
      });
    alert(d.reason == 'limit' ? i18n('tooManyMessagesNotSent') : i18n('messageNotSent'));
  };

  changeBlockBy = (userId: string): void => {
    if (userId == this.data.convo?.user.id && this.pane == 'convo') this.openConvo(userId, true);
  };

  sendTyping: (...args: any[]) => void = throttle(3000, (user: string) => {
    if (this.textStore?.get()) network.typing(user);
  });

  receiveTyping = (userId: string, cancel?: boolean): void => {
    if (this.data.convo?.user.id != userId) return;
    if (this.typing) {
      clearTimeout(this.typing.timeout);
      this.typing = undefined;
    }
    if (!cancel) {
      this.typing = {
        timeout: setTimeout(() => {
          if (this.data.convo?.user.id == userId) this.typing = undefined;
          this.redraw();
        }, 3000),
      };
    }
    this.redraw();
  };

  onReconnect = (): void => {
    // a hidden thread is not reloaded: its GET would mark it read
    if (this.data.convo && this.pane == 'convo') this.openConvo(this.data.convo.user.id, true);
    else
      network.loadContacts().then(data => {
        this.data.contacts = data.contacts;
        this.redraw();
      });
    this.redraw();
  };
}
