// stop when another tab starts. Listen only once
export function cevalRestarter(disable: () => void): void {
  window.lishogi.storage.make('ceval.disable').listen(disable);
}
