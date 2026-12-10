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
  $('#team-subscribe').on('change', function (this: HTMLInputElement) {
    window.lishogi.xhr.text('POST', this.form!.action, {
      formData: { v: String(this.checked) },
    });
  });
}

window.lishogi.registerModule(__bundlename__, main);
