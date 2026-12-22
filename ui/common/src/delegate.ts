export function delegate<E extends Element = HTMLElement>(
  root: EventTarget | null,
  eventName: string,
  selector: string,
  handler: (el: E, e: Event) => void,
): void {
  root?.addEventListener(eventName, e => {
    const el = (e.target as Element).closest<E>(selector);
    if (el) handler(el, e);
  });
}
