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
    friends: any;
    infinitescroll(opts: any, f?: (...args: any[]) => any): any;
    toggleNone(v?: boolean): void;
  }
}

export {};
