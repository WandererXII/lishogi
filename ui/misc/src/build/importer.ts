import { spinnerHtml } from 'common/spinner';

window.lishogi.ready.then(() => {
  const form = document.querySelector<HTMLFormElement>('main.importer form')!;
  const textarea = form.querySelector('textarea')!;
  let readId = 0;
  let reading = false;
  textarea.addEventListener('input', () => {
    readId++;
    reading = false;
  });
  form.addEventListener('submit', e => {
    if (reading) {
      e.preventDefault();
      return;
    }
    setTimeout(() => {
      form.innerHTML = spinnerHtml;
    }, 50);
  });
  if (window.FileReader) {
    function readFile(file: Blob, encoding: string, id: number) {
      reading = !!file;
      if (!file) return;
      const reader = new FileReader();
      reader.onerror = () => {
        if (id === readId) reading = false;
      };
      reader.onload = e => {
        if (id !== readId) return;
        const res = e.target?.result as string;
        if (res && encoding === 'UTF-8' && res.match(/�/)) {
          console.log(
            "UTF-8 didn't work, trying shift-jis, if you still have problems with your import, try converting the file to a different encoding",
          );
          readFile(file, 'shift-jis', id);
        } else {
          reading = false;
          textarea.value = res;
        }
      };
      reader.readAsText(file, encoding);
    }
    const fileInput = form.querySelector<HTMLInputElement>('input[type=file]');
    fileInput?.addEventListener('change', () => {
      readFile(fileInput.files![0], 'UTF-8', ++readId);
    });
  } else form.querySelector('.upload')?.remove();
});
