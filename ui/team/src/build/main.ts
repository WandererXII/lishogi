import { makeChat } from 'chat';
import { wsConnect } from 'common/ws';
import type { TeamData } from '../interface';

function main(data: TeamData) {
  // only viewers with access to the chat get the team socket
  if (data.socketVersion !== undefined)
    wsConnect(`/team/${data.id}`, data.socketVersion, {
      options: { reloadOnResume: true },
    });
  data.chat && makeChat(data.chat);
  const toggle = document.getElementById('team-subscribe') as HTMLInputElement | null;
  if (toggle) {
    // one write at a time, so the last one sent is the last choice; revert on failure
    let saved = toggle.checked;
    let sending = false;
    const sync = () => {
      if (sending || toggle.checked === saved) return;
      sending = true;
      const v = toggle.checked;
      window.lishogi.xhr
        .text('POST', toggle.form!.action, { formData: { v: String(v) } })
        .then(
          () => {
            saved = v;
          },
          () => {
            toggle.checked = saved;
          },
        )
        .finally(() => {
          sending = false;
          sync();
        });
    };
    toggle.addEventListener('change', sync);
  }
}

window.lishogi.registerModule(__bundlename__, main);
