import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  document.querySelectorAll<HTMLFormElement>('.security table form').forEach(form => {
    form.addEventListener('submit', e => {
      e.preventDefault();
      const button = form.querySelector('button')!;
      window.lishogi.xhr
        .formToXhr(form)
        .then(res => {
          // without a session we end up on the signup page
          if (res.redirected) throw res;
          form.closest('tr')!.remove();
        })
        .catch(() => {
          button.disabled = false;
          window.lishogi.announce({ msg: i18n('failedToRevokeAccess') });
        });
      button.disabled = true;
    });
  });
  const smStorage = window.lishogi.storage.make('scrollMoves');

  document.querySelectorAll('form.autosubmit').forEach(form => {
    const action = form.getAttribute('action')!;
    const inputs = form.querySelectorAll('input');
    const currentValue = (input: HTMLInputElement) =>
      input.type === 'checkbox' ? (input.checked ? '1' : '0') : input.value;
    const onSaved = () => {
      window.lishogi.announce({
        tpe: 'success',
        msg: i18n('preferences:yourPreferencesHaveBeenSaved'),
      });
      window.lishogi.storage.fire('reload-round-tabs');
    };
    // defaultChecked marks the persisted choice
    const showPersisted = (name: string) =>
      inputs.forEach(input => {
        if (input.name === name) input.checked = input.defaultChecked;
      });
    const pending = new Map<string, Promise<void>>();
    const onChange = (input: HTMLInputElement) => {
      const name = input.name;
      const value = currentValue(input);
      if (name === 'scrollMoves') {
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
          inputs.forEach(input => {
            if (input.name === name)
              input.defaultChecked = value === (input.type === 'checkbox' ? '1' : input.value);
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
    };
    inputs.forEach(input => {
      input.addEventListener('change', () => onChange(input));
    });
  });
  const scrollMoves = document.querySelector<HTMLInputElement>('#pref_scrollMoves');
  if (scrollMoves) scrollMoves.checked = smStorage.get() !== '0';
});
