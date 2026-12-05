for (const panel of document.querySelectorAll('[data-ranking]')) {
  const type = panel.dataset.ranking;
  const role = type === 'teach' ? 'teacher' : 'learner';
  const status = panel.querySelector('[role=status]');
  const list = panel.querySelector('ol');
  let revision = 0;

  async function load() {
    const current = ++revision;
    list.replaceChildren();
    status.textContent = '';
    if (!panel.open) return;
    status.textContent = 'Loading rankings…';
    try {
      const token = await window.sparkzAuth?.getAccessToken();
      const response = await fetch('/api/skills/popular/' + type, {
        headers: token ? {Authorization: 'Bearer ' + token} : {},
        cache: 'no-store'
      });
      if (current !== revision) return;
      if (response.status === 401 || response.status === 403) {
        const login = document.createElement('a');
        login.href = '/login.html';
        login.textContent = 'Sign in';
        status.replaceChildren(login, ' to view the rankings.');
        return;
      }
      if (!response.ok) throw new Error();
      const skills = await response.json();
      if (current !== revision) return;
      for (const skill of skills) {
        const item = document.createElement('li');
        const row = document.createElement('div');
        row.className = 'ranking-row';
        const count = document.createElement('span');
        count.className = 'ranking-count';
        count.textContent = skill.userCount + ' ' + role + (skill.userCount === 1 ? '' : 's');
        row.append(skill.skillName, count);
        item.append(row);
        list.append(item);
      }
      status.textContent = skills.length ? '' : 'No ' + role + 's have listed skills yet.';
    } catch {
      if (current === revision) status.textContent = 'Could not load the rankings. Close and reopen to retry.';
    }
  }

  panel.addEventListener('toggle', load);
  window.addEventListener('sparkz:auth-changed', load);
}
