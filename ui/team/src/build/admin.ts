import { userTags } from 'common/user-tags';

window.lishogi.ready.then(() => {
  userTags(document.getElementById('form3-leaders') as HTMLTextAreaElement, 30);
});
