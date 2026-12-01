/* Uses the same authenticated API pattern as the match-request page. */
(() => {
  const list = document.getElementById('blocked-people');
  const message = document.getElementById('message');
  let localSession;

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
      try { problem = await response.json(); } catch (_) {}
      throw new Error(problem.detail || `Request failed (${response.status}).`);
    }
    return response.status === 204 ? null : response.json();
  }

  function item(tag, text, className) {
    const node = document.createElement(tag);
    node.textContent = text;
    if (className) node.className = className;
    return node;
  }

  async function load() {
    message.textContent = 'Loading blocked users…';
    list.replaceChildren();
    try {
      const people = await api('/api/blocked-users');
      if (!people.length) {
        message.textContent = 'You have not blocked anyone.';
        return;
      }
      message.textContent = `${people.length} blocked ${people.length === 1 ? 'user' : 'users'}`;
      for (const person of people) {
        const name = person.username || person.firstName || 'Sparkz member';
        const card = item('article', '', 'person blocked-person');
        const details = item('div', '', 'person-identity');
        details.append(item('h2', name), item('p', person.schoolName || ''));
        const unblock = item('button', 'Unblock', 'unblock-user-button');
        unblock.type = 'button';
        unblock.addEventListener('click', async () => {
          unblock.disabled = true;
          try {
            await api(`/api/blocked-users/${person.userId}`, {method: 'DELETE'});
            await load();
          } catch (error) {
            message.textContent = error.message;
            unblock.disabled = false;
          }
        });
        card.append(details, unblock);
        list.append(card);
      }
    } catch (error) {
      message.textContent = error.message;
      message.className = 'error';
    }
  }
  load();
})();
