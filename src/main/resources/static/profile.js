/* #5 supplies window.sparkzAuth.getAccessToken(), as on matches.js/discovery.js. */
(() => {
  const byId = id => document.getElementById(id);
  const weekdays = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
  let session;
  let currentSkills = []; // the user's skills as last loaded, used to warn before a type change removes some

  async function api(path, options = {}) {
    const headers = { Accept: 'application/json', ...options.headers };
    const token = await window.sparkzAuth?.getAccessToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    else {
      if (!session) {
        const response = await fetch('/api/match-session');
        if (!response.ok) throw new Error('Please sign in to manage your profile.');
        session = await response.json();
      }
      if (options.method) headers[session.csrfHeader] = session.csrfToken;
    }
    if (options.body) headers['Content-Type'] = 'application/json';
    const response = await fetch(path, { ...options, headers });
    if (!response.ok) {
      let problem = {};
      try { problem = await response.json(); } catch (_) { /* May be an authentication response. */ }
      throw new Error(problem.detail || `Request failed (${response.status}). Please refresh and try again.`);
    }
    return response.status === 204 ? null : response.json();
  }

  function message(id, text, error = false) {
    const node = byId(id);
    node.textContent = text;
    node.className = error ? 'error' : '';
  }

  function element(tag, text, className) {
    const node = document.createElement(tag);
    if (text) node.textContent = text;
    if (className) node.className = className;
    return node;
  }

  const FIELDS = ['username', 'email', 'firstName', 'lastName', 'schoolName', 'gradeYear',
    'address', 'phone', 'dob', 'timeZone', 'bio', 'avatarUrl', 'userType'];
  let savedMinimum = '';

  /** School choices are the supported schools, the same list onboarding offers. */
  function fillSchools(schools) {
    const select = byId('schoolName');
    for (const school of schools) {
      if (![...select.options].some(o => o.value === school)) select.add(new Option(school, school));
    }
  }

  function fillForm(profile) {
    // Keep a school saved before the list existed visible, so saving doesn't silently clear it.
    if (profile.schoolName && ![...byId('schoolName').options].some(o => o.value === profile.schoolName))
      byId('schoolName').add(new Option(`${profile.schoolName} (not supported)`, profile.schoolName));
    for (const field of FIELDS) byId(field).value = profile[field] || '';
    byId('toggle-status').textContent = profile.accountStatus === 'active' ? 'Deactivate account' : 'Reactivate account';
    // Onboarding status is only set by the questionnaire; editing this form doesn't change it.
    byId('profile-onboarding').hidden = Boolean(profile.onboardingCompleted);
    // Show only the skill lists the saved choice uses: teach-only hides Learning, learn-only hides Teaching.
    byId('learn-column').hidden = profile.userType === 'teacher';
    byId('teach-column').hidden = profile.userType === 'student';
    savedMinimum = String(profile.minStudentRating ?? '');
    byId('minStudentRating').value = savedMinimum;
    byId('min-student-rating-field').hidden = !['teacher', 'both'].includes(profile.userType);
    byId('student-rating-help').hidden = !['teacher', 'both'].includes(profile.userType);
  }

  async function loadProfile() {
    try {
      const [profile, options] = await Promise.all([api('/api/profiles/me'),
        api('/api/profiles/me/onboarding/options').catch(() => ({schools: []}))]);
      fillSchools(options.schools || []);
      fillForm(profile);
    } catch (e) {
      // Not signed in: send them to the login page instead of showing an empty form.
      if (!(await window.sparkzAuth?.getAccessToken()) && /sign in/i.test(e.message)) { window.location.replace('/login.html'); return; }
      message('profile-message', e.message, true);
    }
  }

  // Save feedback sits next to the button: "Saving…", then a green "Saved ✓", a short message and a glow.
  let savedTimer;
  function saveFeedback(state, text = '') {
    const button = byId('profile-save'), status = byId('profile-save-status');
    clearTimeout(savedTimer);
    button.disabled = state === 'saving';
    button.classList.toggle('saved', state === 'saved');
    button.textContent = {saving: 'Saving…', saved: 'Saved ✓'}[state] || 'Save changes';
    status.textContent = text;
    status.className = state === 'error' ? 'error' : '';
    if (state === 'saved') {
      const section = byId('edit-section');
      section.classList.remove('just-saved');
      void section.offsetWidth; // restart the glow if saving twice in a row
      section.classList.add('just-saved');
      savedTimer = setTimeout(() => { button.classList.remove('saved'); button.textContent = 'Save changes'; }, 2500);
    }
  }
  // Editing again after a save means there are unsaved changes: drop the "Saved" state.
  byId('profile-form').addEventListener('input', () => {
    if (byId('profile-save').classList.contains('saved') || byId('profile-save-status').textContent) saveFeedback('idle');
  });

  byId('profile-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (byId('profile-save').disabled) return;
    const body = {};
    for (const field of FIELDS) body[field] = byId(field).value || null;
    const minimum = byId('minStudentRating').value;
    if (minimum !== savedMinimum) body.minStudentRating = minimum === '' ? null : Number(minimum);
    // Learn-only drops teaching skills and teach-only drops learning skills (the server does it); confirm first.
    const dropping = {student: 'teach', teacher: 'learn'}[body.userType];
    const lost = currentSkills.filter(skill => skill.skillType === dropping).map(skill => skill.skillName);
    if (lost.length && !window.confirm(`Switching to "${byId('userType').selectedOptions[0].text}" removes your `
        + `${dropping === 'teach' ? 'teaching' : 'learning'} skills: ${lost.join(', ')}. Continue?`)) return;
    saveFeedback('saving');
    try {
      const profile = await api('/api/profiles/me', { method: 'PUT', body: JSON.stringify(body) });
      fillForm(profile);
      saveFeedback('saved', lost.length ? `Your changes are saved. Removed: ${lost.join(', ')}.` : 'Your changes are saved.');
      loadSkills();
      window.dispatchEvent(new Event('sparkz:auth-changed')); // refresh the header's name
    } catch (e) { saveFeedback('error', e.message); }
  });

  byId('toggle-status').addEventListener('click', async () => {
    const button = byId('toggle-status');
    const activating = button.textContent === 'Reactivate account';
    button.disabled = true;
    try {
      const profile = await api(`/api/profiles/me/${activating ? 'activate' : 'deactivate'}`, { method: 'PUT' });
      fillForm(profile);
      message('profile-message', activating ? 'Account reactivated.' : 'Account deactivated.');
    } catch (e) { message('profile-message', e.message, true); }
    finally { button.disabled = false; }
  });

  // Delete account: the dialog asks the user to type DELETE; the server checks the same word.
  const deleteDialog = byId('delete-dialog'), deleteInput = byId('delete-confirmation'), deleteButton = byId('delete-confirm');
  let deleting = false;
  byId('delete-account').addEventListener('click', () => {
    deleteInput.value = '';
    deleteButton.disabled = true;
    message('delete-message', '');
    deleteDialog.showModal();
    deleteInput.focus();
  });
  byId('delete-cancel').addEventListener('click', () => { if (!deleting) deleteDialog.close(); });
  deleteDialog.addEventListener('cancel', event => { if (deleting) event.preventDefault(); });
  deleteInput.addEventListener('input', () => { deleteButton.disabled = deleting || deleteInput.value.trim() !== 'DELETE'; });
  byId('delete-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (deleting || deleteInput.value.trim() !== 'DELETE') return;
    deleting = true;
    deleteButton.disabled = byId('delete-cancel').disabled = true;
    deleteButton.textContent = 'Deleting…';
    try {
      await api('/api/profiles/me?confirmation=DELETE', { method: 'DELETE' });
    } catch (e) {
      deleting = false;
      byId('delete-cancel').disabled = false;
      deleteButton.disabled = deleteInput.value.trim() !== 'DELETE';
      deleteButton.textContent = 'Delete my account';
      message('delete-message', e.message, true);
      return;
    }
    // The sign-in no longer exists; clearing the stored session can fail, and that's fine.
    try { await window.sparkzAuth?.signOut(); } catch (_) { /* Already gone on the server. */ }
    window.location.replace('/');
  });

  async function loadSkills() {
    try {
      const [catalog, ownSkills] = await Promise.all([api('/api/skills'), api('/api/profiles/me/skills')]);
      currentSkills = ownSkills;
      for (const selectId of ['teach-skill-select', 'learn-skill-select']) {
        byId(selectId).replaceChildren(...catalog.map(skill => {
          const option = element('option', skill.skillName);
          option.value = skill.skillId;
          return option;
        }));
      }
      for (const [type, listId] of [['teach', 'teach-list'], ['learn', 'learn-list']]) {
        const rows = ownSkills.filter(skill => skill.skillType === type);
        const list = byId(listId);
        list.replaceChildren();
        if (!rows.length) { list.append(element('li', `No ${type === 'teach' ? 'teaching' : 'learning'} skills yet.`, 'empty')); continue; }
        for (const skill of rows) {
          const item = element('li');
          item.append(element('span', skill.skillName));
          const remove = element('button', 'Remove');
          remove.type = 'button';
          remove.addEventListener('click', async () => {
            remove.disabled = true;
            try {
              await api(`/api/profiles/me/skills/${skill.skillId}/${skill.skillType}`, { method: 'DELETE' });
              await loadSkills();
            } catch (e) { message('skills-message', e.message, true); remove.disabled = false; }
          });
          item.append(remove);
          list.append(item);
        }
      }
    } catch (e) { message('skills-message', e.message, true); }
  }

  for (const [type, formId, selectId] of [['teach', 'add-teach-form', 'teach-skill-select'], ['learn', 'add-learn-form', 'learn-skill-select']]) {
    byId(formId).addEventListener('submit', async event => {
      event.preventDefault();
      const button = event.target.querySelector('button');
      button.disabled = true;
      try {
        const skillId = byId(selectId).value;
        await api(`/api/profiles/me/skills/${skillId}/${type}`, { method: 'PUT' });
        message('skills-message', 'Skill added.');
        await loadSkills();
      } catch (e) { message('skills-message', e.message, true); }
      finally { button.disabled = false; }
    });
  }

  async function loadAvailability() {
    try {
      const availability = await api('/api/profiles/me/availability');
      renderAvailability(availability);
    } catch (e) { message('availability-message', e.message, true); }
  }

  function renderAvailability(availability) {
    const container = byId('availability-days');
    container.replaceChildren();
    weekdays.forEach((name, index) => {
      const day = index + 1;
      const available = availability.days.includes(day);
      const row = element('div', '', 'availability-day');

      const toggle = element('button', available ? `${name} ✓` : name);
      toggle.type = 'button';
      toggle.setAttribute('aria-pressed', String(available));
      toggle.addEventListener('click', async () => {
        const days = available
          ? availability.days.filter(d => d !== day)
          : [...availability.days, day];
        toggle.disabled = true;
        try {
          const updated = await api('/api/profiles/me/availability/days', { method: 'PUT', body: JSON.stringify({ days }) });
          message('availability-message', 'Availability updated.');
          renderAvailability(updated);
        } catch (e) { message('availability-message', e.message, true); toggle.disabled = false; }
      });
      row.append(toggle);

      if (available) {
        const daySlots = availability.slots.filter(slot => slot.dayOfWeek === day);
        const slotList = element('ul', '', 'slot-list');
        if (!daySlots.length) slotList.append(element('li', 'No time blocks added yet.', 'empty'));
        for (const slot of daySlots) {
          const item = element('li');
          item.append(element('span', `${slot.startTime.slice(0, 5)}–${slot.endTime.slice(0, 5)}`));
          const remove = element('button', 'Remove');
          remove.type = 'button';
          remove.addEventListener('click', async () => {
            remove.disabled = true;
            try {
              await api(`/api/profiles/me/availability/slots/${slot.slotId}`, { method: 'DELETE' });
              await loadAvailability();
            } catch (e) { message('availability-message', e.message, true); remove.disabled = false; }
          });
          item.append(remove);
          slotList.append(item);
        }
        row.append(slotList);

        const form = element('form', '', 'slot-form');
        const startInput = element('input');
        startInput.type = 'time';
        startInput.required = true;
        const endInput = element('input');
        endInput.type = 'time';
        endInput.required = true;
        const addButton = element('button', 'Add time block');
        addButton.type = 'submit';
        form.append(startInput, endInput, addButton);
        form.addEventListener('submit', async event => {
          event.preventDefault();
          addButton.disabled = true;
          try {
            await api('/api/profiles/me/availability/slots', {
              method: 'POST',
              body: JSON.stringify({ dayOfWeek: day, startTime: startInput.value, endTime: endInput.value })
            });
            message('availability-message', 'Time block added.');
            await loadAvailability();
          } catch (e) { message('availability-message', e.message, true); }
          finally { addButton.disabled = false; }
        });
        row.append(form);
      }

      container.append(row);
    });
  }

  loadProfile();
  loadSkills();
  loadAvailability();
})();
