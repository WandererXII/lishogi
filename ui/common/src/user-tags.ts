import { debounce } from './timings';

// Turns a comma separated list of usernames into a tag input with user autocompletion.
// Needs the tagify vendor script on the page.
export function userTags(input: HTMLInputElement | HTMLTextAreaElement, maxTags: number): void {
  const tagify = new window.Tagify(input as HTMLInputElement, {
    pattern: /.{2,}/,
    maxTags,
    whitelist: input.value.trim().split(/\s*,\s*/),
    hooks: {
      beforePaste: (_, data) => {
        data.tagify.settings.enforceWhitelist = false;
        return Promise.resolve(undefined);
      },
    },
  });
  let lastTerm = '';
  const suggest = debounce((term: string) => {
    if (term !== lastTerm) return;
    window.lishogi.xhr.json('GET', '/api/player/autocomplete', { url: { term, names: true } }).then(
      (list: string[]) => {
        if (term !== lastTerm) return;
        tagify.whitelist = list;
        tagify.loading(false).dropdown.show.call(tagify, term);
      },
      () => {
        if (term === lastTerm) tagify.loading(false);
      },
    );
  }, 300);
  tagify.on('input', e => {
    const term = (e.detail as Tagify.TagData).value.trim();
    lastTerm = term;
    if (term.length < 2) {
      tagify.loading(false);
      return;
    }
    tagify.whitelist = [];
    tagify.settings.enforceWhitelist = true;
    // show loading animation and hide the suggestions dropdown
    tagify.loading(true).dropdown.hide.call(tagify);
    suggest(term);
  });
}
