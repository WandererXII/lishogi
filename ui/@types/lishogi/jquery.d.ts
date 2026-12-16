declare global {
  interface JQueryStatic {
    modal: LishogiModal;
  }

  interface LishogiModal {
    (
      html: string | JQuery,
      cls?: string,
      onClose?: () => void,
      withDataAndEvents?: boolean,
    ): JQuery;
    close(): void;
  }

  interface JQuery {
    typeahead: any;
    friends: any;
    spectrum(opts: any): any;
    spectrum(action: string, value: any): any;
    infinitescroll(opts: any, f?: (...args: any[]) => any): any;
    toggleNone(v?: boolean): void;
  }
}

export {};
