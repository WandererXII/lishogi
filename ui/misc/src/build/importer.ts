import { spinnerHtml } from 'common/spinner';

window.lishogi.ready.then(() => {
  const $form = $('main.importer form');
  const $textarea = $form.find('textarea');
  let readId = 0;
  let reading = false;
  $textarea.on('input', () => {
    readId++;
    reading = false;
  });
  $form.on('submit', e => {
    if (reading) {
      e.preventDefault();
      return;
    }
    setTimeout(() => {
      $form.html(spinnerHtml);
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
          $textarea.val(res);
        }
      };
      reader.readAsText(file, encoding);
    }
    $form.find('input[type=file]').on('change', function () {
      readFile((this as any).files[0], 'UTF-8', ++readId);
    });
  } else $form.find('.upload').remove();
});
