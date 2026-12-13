import type { Prop } from 'common/common';
import type { VNode } from 'snabbdom';
import type { PresetCtrl } from './preset';

export interface ChatOpts {
  data: ChatData;
  writeable: boolean;
  blind: boolean;
  timeout: boolean;
  parseMoves: boolean;
  permissions: Permissions;
  timeoutReasons?: ModerationReason[];
  preset?: string;
  noteId?: string;
  noteText?: string;
  plugin?: ChatPlugin;
  alwaysEnabled: boolean;
  withColorTags?: boolean;
  handicap?: boolean;
  players?: {
    sente?: string;
    gote?: string;
  };
  playerFilter?: boolean; // hide lines of non-players (players, during a live game)
  spectatorNote?: boolean; // tell spectators that players can't see their messages
}

export interface ChatPlugin {
  tab: {
    key: string;
    name: string;
  };
  view(): VNode;
}

interface ChatData {
  id: string;
  name: string;
  lines: Array<Line>;
  userId?: string;
  resourceId: string;
  loginRequired: boolean;
  restricted: boolean;
  palantir: boolean;
  domVersion: number;
  maxLineLength: number;
}

export interface Line {
  u?: string; // username
  t: string; // text
  d: boolean; // deleted
  c?: Color;
  r?: boolean; // troll
  title?: string; // sent for mobile, unused here
}

export interface Permissions {
  local?: boolean;
  localProtected?: string[]; // user ids the server never lets local mods time out
  timeout?: boolean;
  shadowban?: boolean;
}

export type Tab = string;

export interface ChatCtrl {
  data: ChatData;
  opts: ChatOpts;
  vm: ViewModel;
  allTabs: Tab[];
  preset: PresetCtrl;
  note?: NoteCtrl;
  moderation(): ModerationCtrl | undefined;
  canPost(): boolean;
  post(text: string): boolean;
  setTab(tab: Tab): void;
  setEnabled(v: boolean): void;
  plugin?: ChatPlugin;
  palantir: ChatPalantir;
  redraw: Redraw;
  destroy(): void;
}

interface ChatPalantir {
  instance?: any;
  loaded: boolean;
  enabled: Prop<boolean>;
}

export interface ViewModel {
  tab: Tab;
  enabled: boolean;
  timeout: boolean;
  writeable: boolean;
}

export interface NoteOpts {
  id: string;
  text?: string;
  redraw: Redraw;
}

export interface NoteCtrl {
  id: string;
  text(): string | undefined;
  loadFailed(): boolean;
  saveFailed(): boolean;
  fetch(): void;
  post(text: string): void;
}

export interface ModerationOpts {
  reasons: ModerationReason[];
  permissions: Permissions;
  redraw: Redraw;
}

export interface ModerationCtrl {
  loading(): boolean;
  data(): ModerationData | undefined;
  reasons: ModerationReason[];
  permissions(): Permissions;
  open(line: HTMLElement): void;
  close(): void;
  timeout(reason: ModerationReason, text: string): void;
}

export interface ModerationData {
  id: string;
  username: string;
  text: string;
  games?: number;
  tos?: boolean;
  history?: ModerationHistoryEntry[];
}

export interface ModerationReason {
  key: string;
  name: string;
}

interface ModerationHistoryEntry {
  reason: string; // ModerationReason key
  mod: string;
  date: number;
}
