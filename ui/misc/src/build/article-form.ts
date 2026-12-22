import Editor from '@toast-ui/editor';
import { maxImageSize } from 'common/image-upload';
import { imageUploadTexts, initCoverImageUpload } from '../image-upload';

function initEditor(selector: string, textareaSelector: string) {
  const el = document.querySelector<HTMLElement>(selector)!;
  const textarea = document.querySelector<HTMLTextAreaElement>(textareaSelector)!;

  const apiKey = el.dataset.imageSecret!;
  const url = el.dataset.imageUrl!;

  const editor = new Editor({
    el,
    height: '500px',
    initialEditType: 'wysiwyg',
    hideModeSwitch: el.dataset.mod !== 'true',
    usageStatistics: false,
    initialValue: textarea.value || '',
    autofocus: false,
    toolbarItems: [
      ['heading', 'bold', 'italic', 'strike'],
      ['hr', 'quote'],
      ['ul', 'ol'],
      ['table', 'image', 'link'], // Added 'image' to the toolbar
      ['code', 'codeblock'],
    ],
    hooks: {
      addImageBlobHook: async (
        blob: Blob | File,
        callback: (url: string, altText?: string) => void,
      ) => {
        if (blob.size > maxImageSize * 1024 * 1024) {
          alert(imageUploadTexts().tooLarge);
          return;
        }

        // Enforce the same file type restrictions
        const allowed = ['image/jpeg', 'image/jpg', 'image/png'];
        if (!allowed.includes(blob.type)) {
          alert(imageUploadTexts().invalidType);
          return;
        }

        try {
          if (!apiKey || !url) {
            throw new Error('Upload configuration missing on editor element.');
          }

          // Use your custom window.lishogi XHR wrapper exactly like your other component
          const response = await window.lishogi.xhr.json(
            'POST',
            `${url}/${document.body.dataset.user}`,
            {
              formData: {
                image: blob,
              },
              url: {
                hash: apiKey,
              },
            },
          );

          const uuid: string = response?.uuid;
          if (!uuid) throw new Error('Server returned no UUID');

          const signedUrl = await window.lishogi.xhr
            .json('GET', `/image-sign/${document.body.dataset.user}/${uuid}`)
            .then(json => json.url);
          const altText = blob instanceof File ? blob.name : 'image';

          callback(signedUrl, altText);
        } catch (err) {
          console.error('Image upload failed:', err);
          alert(err instanceof Error ? err.message : imageUploadTexts().failed);
        }
      },
    },
  });

  const form = textarea.closest('form')!;
  form.addEventListener('submit', () => {
    textarea.value = editor.getMarkdown();
  });
}

window.lishogi.ready.then(() => {
  initEditor('#markdown-editor', '#form3-body');

  initCoverImageUpload('#form3-image');
});
