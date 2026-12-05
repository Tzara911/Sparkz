/* #5 supplies window.sparkzAuth.getAccessToken(), as on matches.js. */
(() => {
  const byId = id => document.getElementById(id);
  const weekdays = ['', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
  let offset = 0, revision = 0;
  const limit = 12;
  let identityAnnounced = false;
  let localSession;
  const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  const windowFields = byId('time-window');
  function updateWindow() {
    const enabled = byId('day').value === 'window';
    windowFields.disabled = !enabled;
    windowFields.hidden = !enabled;
    const start = byId('available-from').value, end = byId('available-until');
    end.setCustomValidity(start && end.value && start >= end.value ? 'Choose an end time after the start time.' : '');
  }
  const skillIds = new Map();
  const normalizeSkill = value =>
    value.trim().toLowerCase();

  const skillInput = byId('skill');
  const skillMenu = byId('skill-options');
  const skillNames = [];
  let highlighted = -1;

  function closeSkills() {
    skillMenu.hidden = true;
    highlighted = -1;
    skillInput.setAttribute('aria-expanded', 'false');
    skillInput.removeAttribute('aria-activedescendant');
  }

  function selectSkill(name) {
    skillInput.value = name;
    skillInput.setCustomValidity('');
    closeSkills();
    skillInput.focus();
  }

  function showSkills(showAll = false) {
    const query = showAll ? '' :
      normalizeSkill(skillInput.value);

    const matches = skillNames.filter(
      name => normalizeSkill(name).includes(query)
    );

    skillMenu.replaceChildren();
    highlighted = -1;
    skillInput.removeAttribute('aria-activedescendant');

    const choices = query ? matches : ['', ...matches];

    choices.forEach((name, index) => {
      const item = document.createElement('div');
      item.textContent = name || 'Any skill';
      item.id = `skill-option-${index}`;
      item.setAttribute('role', 'option');
      item.setAttribute('aria-selected', 'false');
      item.className = 'skill-option';

      item.addEventListener('mousedown', e =>
        e.preventDefault()
      );
      item.addEventListener('click', () =>
        selectSkill(name)
      );

      skillMenu.append(item);
    });

    if (!choices.length) {
      const empty = document.createElement('div');
      empty.textContent = 'No skills found';
      empty.className = 'skill-option';
      empty.setAttribute('role', 'presentation');
      skillMenu.append(empty);
    }

    skillMenu.hidden = false;
    skillInput.setAttribute('aria-expanded', 'true');
  }

  skillInput.addEventListener('input', () => {
    skillInput.setCustomValidity('');
    showSkills();
  });

  skillInput.addEventListener('click', () => {
    if (skillMenu.hidden) showSkills(true);
  });

  byId('skill-toggle').addEventListener('click', () => {
    if (skillMenu.hidden) {
      skillInput.focus();
      showSkills(true);
    } else {
      closeSkills();
    }
  });

  skillInput.addEventListener('keydown', e => {
    if (e.key === 'Escape' || e.key === 'Tab') {
      closeSkills();
      return;
    }

    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      if (skillMenu.hidden) showSkills(true);

      const options = [...skillMenu.querySelectorAll(
        '[role="option"]'
      )];

      if (!options.length) return;

      highlighted = highlighted < 0
        ? (e.key === 'ArrowDown' ? 0 : options.length - 1)
        : Math.max(0, Math.min(options.length - 1,
            highlighted + (e.key === 'ArrowDown' ? 1 : -1)));

      options.forEach((option, index) => {
        option.setAttribute(
          'aria-selected', String(index === highlighted)
        );
      });

      const active = options[highlighted];
      skillInput.setAttribute(
        'aria-activedescendant', active.id
      );
      active.scrollIntoView({block: 'nearest'});
    }

    if (e.key === 'Enter' && !skillMenu.hidden &&
        highlighted >= 0) {
      e.preventDefault();
      skillMenu.querySelectorAll(
        '[role="option"]'
      )[highlighted]?.click();
    }
  });

  document.addEventListener('click', e => {
    if (!byId('skill-picker').contains(e.target)) {
      closeSkills();
    }
  });

  function readFilters() {
    const query = new URLSearchParams({recommended: byId('recommended').value});
    if (byId('min-teacher-rating').value) query.set('minTeacherRating', byId('min-teacher-rating').value);
    if (query.get('recommended') === 'true') query.set('rankingDate', new Date().toISOString().slice(0,10));
    const skillId = skillIds.get(
      normalizeSkill(byId('skill').value)
    );
    if (skillId != null) query.set('skillId', String(skillId));
    if (byId('skill-type').value) query.set('skillType', byId('skill-type').value);
    const day = byId('day').value;
    if (day === 'window') {
      query.set('date', byId('available-date').value);
      query.set('startTime', byId('available-from').value);
      query.set('endTime', byId('available-until').value);
      query.set('timeZone', timeZone);
    } else if (day) {
      query.set('day', day);
    }
    return query;
  }
  byId('filter-zone').textContent = timeZone;
  byId('day').addEventListener('change', updateWindow);
  windowFields.addEventListener('input', updateWindow);
  updateWindow();
  let appliedFilters = readFilters();
  function element(tag, text, className) {
    const node = document.createElement(tag);
    node.textContent = text;
    if (className) node.className = className;
    return node;
  }
  async function api(path, options = {}) {
    const headers = {Accept: 'application/json', ...options.headers};
    const token = await window.sparkzAuth?.getAccessToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    else if (options.method) {
      if (!localSession) {
        const sessionResponse = await fetch('/api/match-session');
        if (!sessionResponse.ok) throw new Error('Please sign in to manage blocked users.');
        localSession = await sessionResponse.json();
      }
      headers[localSession.csrfHeader] = localSession.csrfToken;
    }
    const response = await fetch(path, {...options, headers});
    if (!response.ok) {
      let problem = {};
      try { problem = await response.json(); } catch (_) { /* Basic auth can return an empty body. */ }
      throw Object.assign(new Error(problem.detail || (response.status === 401 ? 'Please sign in to discover people.' : `Could not load people (${response.status}).`)),
        {code: problem.code});
    }
    if (!identityAnnounced) {
      identityAnnounced = true;
      window.dispatchEvent(new Event('sparkz:auth-changed'));
    }
    return response.status === 204 ? null : response.json();
  }
  function render(person, explanation) {
    const card = element('article', '', 'person');
    const name = person.username || person.firstName || 'Sparkz member';
    const heading = element('div', '', 'person-heading');
    const avatar = element('span', Array.from(name.trim())[0]?.toLocaleUpperCase() || '?', 'person-avatar');
    avatar.setAttribute('aria-hidden', 'true');
    const identity = element('div', '', 'person-identity');
    identity.append(element('h2', name), element('p', person.schoolName, 'person-school'));
    if (person.reciprocal) identity.append(element('span', 'A two-way spark ✦', 'badge'));
    heading.append(avatar, identity);
    card.append(heading);
    card.append(element('p', person.bio || 'No introduction added yet.', 'person-bio'));
    if (person.teacherRating != null || person.studentRating != null) {
      const ratings = [person.teacherRating == null ? null : `Teacher rating: ${person.teacherRating.toFixed(1)} / 5`,
        person.studentRating == null ? null : `Student rating: ${person.studentRating.toFixed(1)} / 5`].filter(Boolean);
      card.append(element('p', ratings.join(' · '), 'person-ratings'));
    }
    for (const type of ['teach', 'learn']) {
      const row = element('div', '', 'skill-row');
      const tags = element('div', '', 'skill-tags');
      const skills = person.skills.filter(s => s.skillType === type);
      for (const skill of skills) tags.append(element('span', skill.skillName, 'skill-tag'));
      if (!skills.length) tags.append(element('span', 'Not added yet', 'no-skills'));
      row.append(element('h3', type === 'teach' ? 'Can teach:' : 'Wants to learn:'), tags);
      card.append(row);
    }
    const availability = element('div', '', 'availability-row');
    const days = element('div', '', 'day-tags');
    for (const day of person.availableDays) {
      const shared = person.commonDays.includes(day);
      const chip = element('span', weekdays[day].slice(0, 3), `day-tag${shared ? ' is-shared' : ''}`);
      chip.title = shared ? `You are both available on ${weekdays[day]}` : weekdays[day];
      chip.setAttribute('aria-label', chip.title);
      days.append(chip);
    }
    if (!person.availableDays.length) days.append(element('span', 'No days shared yet', 'no-skills'));
    availability.append(element('h3', 'Available days:'), days);
    card.append(availability);
    const reason = explanation || (person.reciprocal ? 'You can teach each other.' : person.reasons[0]);
    if (reason) {
      const note = element('p', '', 'match-note');
      const spark = element('span', '✦', 'spark');
      spark.setAttribute('aria-hidden', 'true');
      note.append(spark, element('span', reason));
      card.append(note);
    }
    const actions = element('div', '', 'person-actions');
    if (person.matchStatus) actions.append(element('p', person.matchStatus === 'accepted' ? 'You are already matched.' : 'A match request is pending.', 'match-state'));
    else {
      const recommended = appliedFilters.get('recommended') === 'true';
      const selectedSkill = Number(appliedFilters.get('skillId'));
      const options = recommended ? person.canLearn : [...person.canLearn, ...person.canTeach];
      const compatible = new Map(options.map(s => [s.skillId, s]));
      if (recommended && selectedSkill && !compatible.has(selectedSkill)) {
        const skill = person.skills.find(s => s.skillId === selectedSkill);
        actions.append(element('p', `Add ${skill?.skillName || "the selected skill"} to your learning profile before requesting it.`, 'match-state'));
      } else if (compatible.size) {
        const link = element('a', `Connect with ${person.firstName || name}`, 'connect-link');
        const arrow = element('span', '', 'link-arrow');
        arrow.innerHTML = '<svg viewBox="0 0 20 20" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M5 15 15 5M5 5h10v10"/></svg>';
        arrow.setAttribute('aria-hidden', 'true');
        link.append(arrow);
        const setSkill = skill => {
          link.href = `/matches.html?${new URLSearchParams({receiverId: person.userId, skillId: skill.skillId})}`;
          link.setAttribute('aria-label', `Connect with ${person.firstName || name} over ${skill.skillName}`);
        };
        const initialSkill = compatible.get(selectedSkill) || compatible.values().next().value;
        setSkill(initialSkill);
        if (compatible.size > 1) {
          const label = element('label', 'Connect over', 'skill-choice');
          const select = element('select', '');
          for (const skill of compatible.values()) {
            const option = element('option', skill.skillName);
            option.value = String(skill.skillId);
            select.append(option);
          }
          select.value = String(initialSkill.skillId);
          select.addEventListener('change', () => setSkill([...compatible.values()].find(s => String(s.skillId) === select.value)));
          label.append(select);
          actions.append(label);
        }
        actions.append(link);
      } else actions.append(element('p', 'No shared skill match yet.', 'match-state'));
    }
    const blockButton = element('button', 'Block user', 'block-user-button');
    blockButton.type = 'button';
    blockButton.addEventListener('click', async () => {
      if (!window.confirm(`Block ${name}? They will no longer appear to you, and you will not appear to them.`)) return;
      blockButton.disabled = true;
      try {
        await api(`/api/blocked-users/${person.userId}`, {method: 'POST'});
        card.remove();
        byId('message').textContent = `${name} was blocked.`;
      } catch (error) {
        byId('message').textContent = error.message;
        byId('message').className = 'error';
        blockButton.disabled = false;
      }
    });
    actions.append(blockButton);
    card.append(actions);
    return card;
  }
  function onboardingLink() {
    const link = element('a', 'Go to onboarding →');
    link.href = '/onboarding.html';
    return link;
  }
  // Browsing is open before onboarding, but matching isn't: say so up front.
  async function remindAboutOnboarding() {
    try {
      const me = await api('/api/profiles/me');
      if (me?.onboardingCompleted) return;
      const note = element('p', 'Finish your onboarding questionnaire to send match requests. ', 'match-state');
      note.append(onboardingLink());
      byId('people').before(note);
    } catch (_) { /* Browse still works without this reminder. */ }
  }
  async function load() {
    const current = ++revision;
    byId('people').setAttribute('aria-busy', 'true');
    byId('message').textContent = 'Finding people…';
    byId('message').className = '';
    byId('previous').disabled = byId('next').disabled = true;
    const query = new URLSearchParams(appliedFilters);
    query.set('offset', offset);
    query.set('limit', limit);
    try {
      const data = await api(`/api/discovery?${query}`);
      if (current !== revision) return;
      byId('people').replaceChildren(...data.profiles.map(p => render(p,data.explanations?.[p.userId])));
      if (!data.profiles.length) byId('people').append(element('p', appliedFilters.get('recommended') === 'true' ? 'No matching teachers. Add a learning skill, select a skill, or try ordinary Browse.' : 'No people found. Try another skill or available day.', 'empty'));
      byId('message').textContent = `${data.total} ${data.total === 1 ? 'person' : 'people'} to meet`;
      byId('page-count').textContent = data.total ? `${offset + 1}–${offset + data.profiles.length} of ${data.total}` : '0 results';
      byId('previous').disabled = offset === 0;
      byId('next').disabled = offset + limit >= data.total;
    } catch (e) {
      if (current === revision) {
        byId('people').replaceChildren();
        byId('page-count').textContent = '';
        byId('message').textContent = e.message;
        byId('message').className = 'error';
        if (e.code === 'onboarding_required' || e.code === 'teacher_cannot_browse') byId('message').append(' ', onboardingLink());
      }
    } finally { if (current === revision) byId('people').setAttribute('aria-busy', 'false'); }
  }
  byId('filters').addEventListener('submit', e => {
    e.preventDefault();

    const skillInput = byId('skill');
    const name = normalizeSkill(skillInput.value);

    if (name && !skillIds.has(name)) {
      skillInput.setCustomValidity(
        'Please select a skill from the list.'
      );
      skillInput.reportValidity();
      return;
    }

    appliedFilters = readFilters();
    offset = 0;
    load();
  });
  byId('previous').addEventListener('click', () => { offset = Math.max(0, offset - limit); load(); });
  byId('next').addEventListener('click', () => { offset += limit; load(); });
  (async () => {
    try {
      const skills = await api('/api/skills');
      for (const skill of skills) {
        skillNames.push(skill.skillName);
        skillIds.set(
          normalizeSkill(skill.skillName),
          skill.skillId
        );
      }
    } catch (e) { byId('message').textContent = e.message; }
    remindAboutOnboarding();
    await load();
  })();
})();
