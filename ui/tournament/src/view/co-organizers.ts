import { loadCssPath, loadVendorScript } from 'common/assets';
import { modalJs } from 'common/modal';
import { userTags } from 'common/user-tags';
import { i18n } from 'i18n';

export function coOrganizersModal(template: HTMLTemplateElement): void {
  Promise.all([loadCssPath('misc.tagify'), loadVendorScript('tagify', 'tagify.js')])
    .then(() => {
      // a fresh copy each time, so cancelled changes are gone
      const form = template.content.querySelector('form')!.cloneNode(true) as HTMLFormElement;
      const input = form.querySelector('textarea')!;

      const title = document.createElement('h2');
      title.className = 'tour-modal__title';
      title.textContent = i18n('coOrganizers');
      const content = document.createElement('div');
      content.append(title, form);

      modalJs({
        class: 'tour-modal co-organizers-modal',
        content,
        onInsert: wrap => {
          form.querySelector('.form-actions a')?.addEventListener('click', e => {
            e.preventDefault();
            wrap.querySelector<HTMLElement>('.close')?.click();
          });
          userTags(input, Number(input.dataset.max));
          content.querySelector<HTMLElement>('.tagify__input')?.focus();
        },
      });
    })
    .catch(() => {
      window.lishogi.reload();
    });
}
