import type LobbyController from './ctrl';
import * as hookRepo from './hook-repo';
import type { Hook } from './interfaces';

// Keeps the lobby tabs of one browser in step.
// Guests have no account to tell their offers by, so their tabs share the id of the latest one.
export default class BrowserTabs {
  private anonHook = window.lishogi.storage.make('lobby.anon-hook');
  private cancelHook = window.lishogi.storage.make('lobby.cancel-hook');
  private gameStart = window.lishogi.storage.make('lobby.game-start');
  private anonHookId: string | undefined;

  constructor(readonly ctrl: LobbyController) {
    this.anonHookId = this.storedAnonHookId();

    this.anonHook.listen(e => {
      this.anonHookId = e.value;
      if (!ctrl.isAnon) return;
      hookRepo.refreshActions(ctrl);
      ctrl.redraw();
    });
    this.cancelHook.listen(e => ctrl.socket.send('cancel', e.value));
    this.gameStart.listen(() => {
      if (ctrl.isAnon) ctrl.socket.send('cancel');
      else ctrl.refreshNowPlaying();
    });
  }

  isAnonHook = (id: string): boolean => this.ctrl.isAnon && id === this.anonHookId;

  hookCreated = (id: string): void => {
    if (!this.ctrl.isAnon) return;
    this.anonHookId = id;
    this.anonHook.fire(id);
  };

  // the server only lets a guest cancel from the tab that made the offer
  cancel = (hook: Hook): void => {
    this.ctrl.socket.send('cancel', hook.id);
    if (this.ctrl.isAnon && hook.sri !== window.lishogi.sri) this.cancelHook.fire(hook.id);
  };

  gameStarted = (): void => this.gameStart.fire();

  private storedAnonHookId(): string | undefined {
    try {
      return JSON.parse(this.anonHook.get() || 'null')?.value;
    } catch {
      return;
    }
  }
}
