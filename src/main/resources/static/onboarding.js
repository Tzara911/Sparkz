// Onboarding questionnaire. Loads the user's current answers (so it doubles as "edit onboarding"),
// optionally sets a Supabase password, then saves everything with PUT /api/profiles/me/onboarding.
(() => {
  const byId = id => document.getElementById(id);
  const DAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
  const SKILL_NAME = /^[\p{L}\p{N} +#&./'()-]+$/u; // same rule as SkillCatalog.java
  const MAX_SKILL = 50;
  const MIN_PASSWORD = 8;
  let localSession;      // local demo only (no Supabase): Basic session + CSRF token
  let supabaseClient;    // null in the local demo, where there's no Supabase password to set
  let passwordRequired = false;
  const pickers = {};

  function say(text, isError = false) {
    byId('ob-message').textContent = text;
    byId('ob-message').dataset.state = isError ? 'error' : 'info';
  }

  async function api(path, options = {}) {
    const headers = {Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest'};
    const token = await window.sparkzAuth?.getAccessToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    else {
      if (!localSession) {
        const res = await fetch('/api/match-session', {headers: {'X-Requested-With': 'XMLHttpRequest'}});
        if (!res.ok) throw Object.assign(new Error('Please sign in first.'), {status: 401});
        localSession = await res.json();
      }
      if (options.method) headers[localSession.csrfHeader] = localSession.csrfToken;
    }
    if (options.body) headers['Content-Type'] = 'application/json';
    const response = await fetch(path, {...options, headers, cache: 'no-store'});
    if (!response.ok) {
      let problem = {};
      try { problem = await response.json(); } catch (_) { /* empty body */ }
      throw Object.assign(new Error(problem.detail || `Request failed (${response.status}).`), {status: response.status});
    }
    return response.status === 204 ? null : response.json();
  }

  function chip(container, name, value, label, checked) {
    const wrap = document.createElement('label');
    wrap.className = 'ob-choice';
    const input = document.createElement('input');
    input.type = 'checkbox';
    input.name = name;
    input.value = String(value);
    input.checked = checked;
    const text = document.createElement('span');
    text.textContent = label;
    wrap.append(input, text);
    container.append(wrap);
  }

  // ---- Skill picker -------------------------------------------------------------------------
  const normalize = s => s.trim().replace(/\s+/g, ' ').toLowerCase();
  // Same display rule as the server: capitalize the first letter of each word, keep the rest as typed.
  const displayName = s => s.trim().replace(/\s+/g, ' ').split(' ')
    .map(w => w ? w[0].toLocaleUpperCase() + w.slice(1) : w).join(' ');

  /** How well a catalog skill matches what was typed (0 = not at all). Case-insensitive. */
  function score(skill, query) {
    const name = normalize(skill.skillName);
    if (name === query) return 100;
    if (name.startsWith(query)) return 80;
    const words = name.split(/[\s/&+.()-]+/);
    if (words.some(w => w.startsWith(query))) return 60;
    if (name.includes(query)) return 40;
    const typed = query.split(' ');
    if (typed.every(t => words.some(w => w.startsWith(t)))) return 30; // "learn mach" -> "Machine Learning"
    if (skill.description && normalize(skill.description).includes(query)) return 10;
    return 0;
  }

  function makePicker(type, catalog, initial) {
    const root = document.querySelector(`[data-picker="${type}"]`);
    const listId = `ob-${type}-options`;
    root.innerHTML = `
      <ul class="ob-selected" aria-label="Selected skills"></ul>
      <div class="ob-combo">
        <input type="text" role="combobox" aria-autocomplete="list" aria-expanded="false" aria-controls="${listId}"
               aria-labelledby="ob-${type}-label" autocomplete="off" maxlength="${MAX_SKILL}"
               placeholder="Start typing a skill, e.g. Guitar or Spanish">
        <ul class="ob-options" id="${listId}" role="listbox" hidden></ul>
      </div>
      <p class="ob-picker-msg" role="status" aria-live="polite"></p>`;
    const selectedList = root.querySelector('.ob-selected');
    const input = root.querySelector('input');
    const options = root.querySelector('.ob-options');
    const msg = root.querySelector('.ob-picker-msg');
    const selected = new Map(); // normalized name -> {id (null if new), name}
    let shown = [];             // current suggestions: {skill} or {add: name}
    let active = -1;

    function renderSelected() {
      selectedList.replaceChildren(...[...selected.values()].map(item => {
        const li = document.createElement('li');
        li.append(item.name);
        if (item.id == null) {
          const tag = document.createElement('span');
          tag.className = 'ob-new';
          tag.textContent = 'new';
          tag.title = 'This skill will be added to Sparkz when you save';
          li.append(tag);
        }
        const remove = document.createElement('button');
        remove.type = 'button';
        remove.textContent = '×';
        remove.setAttribute('aria-label', `Remove ${item.name}`);
        remove.addEventListener('click', () => { selected.delete(normalize(item.name)); renderSelected(); input.focus(); });
        li.append(remove);
        return li;
      }));
    }

    function close() {
      options.hidden = true;
      input.setAttribute('aria-expanded', 'false');
      input.removeAttribute('aria-activedescendant');
      active = -1;
    }

    function highlight(index) {
      active = index;
      [...options.children].forEach((li, i) => li.setAttribute('aria-selected', String(i === index)));
      if (index >= 0) {
        input.setAttribute('aria-activedescendant', options.children[index].id);
        options.children[index].scrollIntoView({block: 'nearest'});
      } else input.removeAttribute('aria-activedescendant');
    }

    function suggest() {
      msg.textContent = '';
      const query = normalize(input.value);
      if (!query) { close(); return; }
      shown = catalog
        .map(skill => ({skill, s: score(skill, query)}))
        .filter(x => x.s > 0 && !selected.has(normalize(x.skill.skillName)))
        .sort((a, b) => b.s - a.s || a.skill.skillName.localeCompare(b.skill.skillName))
        .slice(0, 6)
        .map(x => ({skill: x.skill}));
      const exists = catalog.some(s => normalize(s.skillName) === query) || selected.has(query);
      if (!exists) shown.push({add: displayName(input.value)});
      options.replaceChildren(...shown.map((option, i) => {
        const li = document.createElement('li');
        li.id = `${listId}-${i}`;
        li.setAttribute('role', 'option');
        if (option.add) {
          li.className = 'ob-add';
          li.textContent = `+ Add "${option.add}" as a new skill`;
        } else {
          li.textContent = option.skill.skillName;
          if (option.skill.description) {
            const d = document.createElement('span');
            d.className = 'ob-desc';
            d.textContent = option.skill.description;
            li.append(d);
          }
        }
        li.addEventListener('mousedown', e => { e.preventDefault(); choose(option); });
        return li;
      }));
      options.hidden = shown.length === 0;
      input.setAttribute('aria-expanded', String(!options.hidden));
      highlight(shown.length ? 0 : -1);
    }

    function choose(option) {
      if (option.skill) {
        selected.set(normalize(option.skill.skillName), {id: option.skill.skillId, name: option.skill.skillName});
      } else {
        const name = option.add;
        if (name.length > MAX_SKILL) { msg.textContent = `Skill names must be ${MAX_SKILL} characters or fewer.`; return; }
        if (!SKILL_NAME.test(name)) { msg.textContent = "Use letters, numbers, spaces and + # & . / ' ( ) - only."; return; }
        // Typing an existing skill in any case selects the existing one instead of adding a duplicate.
        const existing = catalog.find(s => normalize(s.skillName) === normalize(name));
        selected.set(normalize(name), existing ? {id: existing.skillId, name: existing.skillName} : {id: null, name});
      }
      input.value = '';
      close();
      renderSelected();
    }

    input.addEventListener('input', suggest);
    input.addEventListener('focus', () => { if (input.value) suggest(); });
    input.addEventListener('blur', close);
    input.addEventListener('keydown', e => {
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        if (options.hidden) { suggest(); return; }
        const n = shown.length;
        if (n) highlight((active + (e.key === 'ArrowDown' ? 1 : -1) + n) % n);
      } else if (e.key === 'Enter') {
        e.preventDefault(); // never submit the whole form from the skill box
        if (!input.value.trim()) return;
        if (options.hidden) suggest();
        if (shown[active]) choose(shown[active]);
      } else if (e.key === 'Escape' && !options.hidden) {
        e.preventDefault();
        close();
      } else if (e.key === 'Backspace' && !input.value && selected.size) {
        selected.delete([...selected.keys()].at(-1));
        renderSelected();
      }
    });

    for (const item of initial) selected.set(normalize(item.name), item);
    renderSelected();

    return {
      count: () => selected.size,
      ids: () => [...selected.values()].filter(i => i.id != null).map(i => i.id),
      newNames: () => [...selected.values()].filter(i => i.id == null).map(i => i.name),
      focus: () => input.focus(),
    };
  }

  // ---- Page -------------------------------------------------------------------------------
  const checked = name => [...document.querySelectorAll(`input[name="${name}"]:checked`)].map(i => Number(i.value));
  const selectedType = () => document.querySelector('input[name="ob-type"]:checked')?.value || '';

  function showSkillGroups() {
    const type = selectedType();
    byId('ob-teach-group').hidden = !(type === 'teacher' || type === 'both');
    byId('ob-learn-group').hidden = !(type === 'student' || type === 'both');
    byId('ob-skills-hint').textContent = type
      ? "Type to search. Pick a match, or press Enter to add a skill that isn't listed yet."
      : 'Choose how you want to use Sparkz first.';
  }

  async function setUpPassword(profile) {
    supabaseClient = await window.sparkzAuth?.client?.();
    if (!supabaseClient) return; // local demo: no Supabase accounts
    const session = await window.sparkzAuth.getSession();
    const email = session?.user?.email || profile.email;
    passwordRequired = !profile.onboardingCompleted;
    byId('ob-password-hint').textContent = passwordRequired
      ? `Set a password so you can also sign in with ${email || 'your email'} and a password, not just Google.`
      : `Change the password you use to sign in with ${email || 'your email'}. Leave both boxes blank to keep your current one.`;
    byId('ob-password-step').hidden = false;
  }

  async function init() {
    let profile, options, catalog, mine, availability;
    try {
      [profile, options, catalog, mine, availability] = await Promise.all([
        api('/api/profiles/me'),
        api('/api/profiles/me/onboarding/options'),
        api('/api/skills'),
        api('/api/profiles/me/skills').catch(() => []),
        api('/api/profiles/me/availability').catch(() => ({days: []})),
      ]);
    } catch (e) {
      if (e.status === 401 || e.status === 403) { window.location.replace('/login.html'); return; }
      byId('ob-loading').textContent = e.message || 'The questionnaire could not be loaded. Please refresh.';
      return;
    }

    byId('ob-done').hidden = !profile.onboardingCompleted;
    byId('ob-first').value = profile.firstName || '';
    byId('ob-last').value = profile.lastName || '';
    byId('ob-username').value = profile.username || '';
    byId('ob-bio').value = profile.bio || '';

    for (const school of options.schools) {
      const option = document.createElement('option');
      option.value = option.textContent = school;
      byId('ob-school').append(option);
    }
    byId('ob-school').value = options.schools.includes(profile.schoolName) ? profile.schoolName : '';
    if (profile.gradeYear) {
      if (![...byId('ob-grade').options].some(o => o.value === profile.gradeYear)) {
        byId('ob-grade').append(new Option(profile.gradeYear, profile.gradeYear));
      }
      byId('ob-grade').value = profile.gradeYear;
    }

    const radio = document.querySelector(`input[name="ob-type"][value="${profile.userType}"]`);
    if (radio) radio.checked = true;
    document.querySelectorAll('input[name="ob-type"]').forEach(r => r.addEventListener('change', showSkillGroups));

    for (const type of ['teach', 'learn']) {
      const initial = mine.filter(s => s.skillType === type).map(s => ({id: s.skillId, name: s.skillName}));
      pickers[type] = makePicker(type, catalog, initial);
    }
    DAYS.forEach((label, i) => chip(byId('ob-days'), 'ob-day', i + 1, label, (availability.days || []).includes(i + 1)));
    byId('ob-zone').textContent = zone ? `Time zone: ${profile.timeZone || zone}` : '';

    await setUpPassword(profile);
    showSkillGroups();
    byId('ob-loading').hidden = true;
    byId('ob-form').hidden = false;
  }

  function validate() {
    for (const id of ['ob-first', 'ob-last', 'ob-username', 'ob-school', 'ob-grade']) {
      const field = byId(id);
      if (!field.checkValidity()) { field.focus(); return `Please check: ${field.closest('label').firstChild.textContent.trim()}.`; }
    }
    const type = selectedType();
    if (!type) { document.querySelector('input[name="ob-type"]').focus(); return 'Choose whether you want to learn, teach or both.'; }
    if (type !== 'student' && !pickers.teach.count()) { pickers.teach.focus(); return 'Add at least one skill you can teach.'; }
    if (type !== 'teacher' && !pickers.learn.count()) { pickers.learn.focus(); return 'Add at least one skill you want to learn.'; }
    if (!checked('ob-day').length) return 'Pick at least one day you are usually available.';
    if (supabaseClient) {
      const password = byId('ob-password').value, confirm = byId('ob-password-confirm').value;
      if (passwordRequired || password || confirm) {
        if (password.length < MIN_PASSWORD) { byId('ob-password').focus(); return `Your password needs at least ${MIN_PASSWORD} characters.`; }
        if (password !== confirm) { byId('ob-password-confirm').focus(); return 'The two passwords do not match.'; }
      }
    }
    return '';
  }

  /** Sets the password on the user's Supabase account. It never goes to the Sparkz server. */
  async function savePassword() {
    const password = byId('ob-password').value;
    if (!supabaseClient || !password) return;
    const {error} = await supabaseClient.auth.updateUser({password});
    if (error && error.code !== 'same_password') throw new Error(error.message || 'Your password could not be set.');
    byId('ob-password').value = byId('ob-password-confirm').value = '';
    passwordRequired = false;
  }

  byId('ob-form').addEventListener('submit', async event => {
    event.preventDefault();
    const problem = validate();
    if (problem) { say(problem, true); return; }
    const type = selectedType();
    const teaches = type !== 'student', learns = type !== 'teacher';
    const button = byId('ob-submit');
    button.disabled = true;
    say('Saving…');
    try {
      await savePassword();
      await api('/api/profiles/me/onboarding', {method: 'PUT', body: JSON.stringify({
        firstName: byId('ob-first').value.trim(),
        lastName: byId('ob-last').value.trim(),
        username: byId('ob-username').value.trim(),
        schoolName: byId('ob-school').value,
        gradeYear: byId('ob-grade').value,
        userType: type,
        bio: byId('ob-bio').value.trim(),
        timeZone: zone,
        availableDays: checked('ob-day'),
        teachSkillIds: teaches ? pickers.teach.ids() : [],
        learnSkillIds: learns ? pickers.learn.ids() : [],
        newTeachSkills: teaches ? pickers.teach.newNames() : [],
        newLearnSkills: learns ? pickers.learn.newNames() : [],
      })});
      window.dispatchEvent(new Event('sparkz:auth-changed')); // refresh the header's profile
      window.location.assign('/profile.html');
    } catch (e) {
      say(e.message || 'Your answers could not be saved. Please try again.', true);
      button.disabled = false;
    }
  });

  init();
})();
