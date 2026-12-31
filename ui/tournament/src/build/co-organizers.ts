import { userTags } from 'common/user-tags';

window.lishogi.ready.then(() => {
  const input = document.getElementById('form3-coOrganizers') as HTMLTextAreaElement;
  userTags(input, Number(input.dataset.max));
});
