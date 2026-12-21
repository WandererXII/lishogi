import type { Role, Rules } from 'shogiops/types';

export interface EditorData {
  baseUrl: string;
  sfen: string;
  variant: Rules;
  options: EditorOptions;
  pref: any;
  // only from the study chapter form
  element?: HTMLElement;
  embed?: boolean;
}

export interface EditorOptions {
  orientation?: Color;
  onChange?: (sfen: string, variant: VariantKey, orientation: Color) => void;
}

export interface EditorState {
  sfen: string;
  playableSfen: string | undefined;
}

export interface HistoryEntry {
  rules: Rules;
  sfen: Sfen;
}

export type SpecialSelected = 'pointer' | 'trash';
export function isSpecialSelected(s: string): s is SpecialSelected {
  return ['pointer', 'trash'].includes(s);
}

export type Selected = SpecialSelected | [Color, Role];
