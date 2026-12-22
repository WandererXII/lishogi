import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  $('.security table form').on('submit', function (this: HTMLFormElement) {
    const $row = $(this).parent().parent();
    const $button = $(this).find('button');
    window.lishogi.xhr
      .formToXhr(this)
      .then(res => {
        // without a session we end up on the signup page
        if (res.redirected) throw res;
        $row.fadeOut(300, function () {
          $(this).remove();
        });
      })
      .catch(() => {
        $button.prop('disabled', false);
        window.lishogi.announce({ msg: i18n('failedToRevokeAccess') });
      });
    $button.prop('disabled', true);
    return false;
  });
  const smStorage = window.lishogi.storage.make('scrollMoves');

  $<HTMLFormElement>('form.autosubmit').each(function (this: HTMLFormElement) {
    const action = this.getAttribute('action')!;
    const $inputs = $(this).find<HTMLInputElement>('input');
    const onSaved = () => {
      window.lishogi.announce({
        tpe: 'success',
        msg: i18n('preferences:yourPreferencesHaveBeenSaved'),
      });
      window.lishogi.storage.fire('reload-round-tabs');
    };
    // defaultChecked marks the persisted choice
    const showPersisted = (name: string) =>
      $inputs.each(function () {
        if (this.name === name) this.checked = this.defaultChecked;
      });
    const pending = new Map<string, Promise<void>>();
    $inputs.on('change', function (this: HTMLInputElement) {
      const { name, value } = this;
      if (name === 'behavior.scrollMoves') {
        smStorage.set(value);
        onSaved();
        return;
      }
      // Send changes to the same preference in order, even on a slow connection.
      const save = (pending.get(name) ?? Promise.resolve())
        .then(() => window.lishogi.xhr.text('POST', action, { formData: { [name]: value } }))
        .then(res => {
          // without a session we get the signup page
          if (res !== 'saved') throw res;
          $inputs.each(function () {
            if (this.name === name) this.defaultChecked = this.value === value;
          });
          onSaved();
        })
        .catch(() => window.lishogi.announce({ msg: i18n('failedToSavePreference') }))
        .then(() => {
          if (pending.get(name) !== save) return;
          pending.delete(name);
          showPersisted(name);
        });
      pending.set(name, save);
    });
  });
  $(`#irbehavior_scrollMoves_${smStorage.get() || 1}`).prop('checked', true);
});
