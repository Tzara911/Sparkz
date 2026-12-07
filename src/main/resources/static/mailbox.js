/* Mailbox: match-request alerts for the signed-in user. Uses the same auth pattern as matches.js:
   a Supabase Bearer token when available, otherwise the local Basic/CSRF demo session. */
(() => {
  const byId = id => document.getElementById(id);
  const positiveId = value => Number.isSafeInteger(value) && value > 0;
  let sessionPromise, loadRevision = 0, authRevision = 0, internalAuthEvent = false;
  const busy = new Set();
  const say = (text, error = false) => { byId('mailbox-message').textContent = text; byId('mailbox-message').className = `mailbox-message${error ? ' error' : ''}`; };
  function element(tag, text = '', className) {
    const node = document.createElement(tag); node.textContent = text;
    if (className) node.className = className;
    return node;
  }
  async function localSession() {
    if (!sessionPromise) sessionPromise = (async () => {
      const response = await fetch('/api/match-session', {cache: 'no-store'});
      if (!response.ok) throw Object.assign(new Error('Please sign in to view your mailbox.'), {status: response.status});
      const session = await response.json();
      internalAuthEvent = true;
      try { window.dispatchEvent(new Event('sparkz:auth-changed')); } finally { internalAuthEvent = false; }
      return session;
    })().catch(error => { sessionPromise = undefined; throw error; });
    return sessionPromise;
  }
  async function api(path, options = {}) {
    const controller = new AbortController(), timeout = setTimeout(() => controller.abort(), 10000);
    const writing = Boolean(options.method && options.method !== 'GET');
    try {
      const headers = {Accept: 'application/json', ...options.headers};
      const token = await window.sparkzAuth?.getAccessToken();
      if (token) headers.Authorization = `Bearer ${token}`;
      else { const session = await localSession(); if (writing) headers[session.csrfHeader] = session.csrfToken; }
      if (options.body) headers['Content-Type'] = 'application/json';
      let response;
      try { response = await fetch(path, {...options, headers, signal: controller.signal, cache: 'no-store'}); }
      catch (_) { throw new Error('Your mailbox could not be reached. Check your connection and refresh.'); }
      if (!response.ok) {
        if (response.status === 401 || response.status === 403) sessionPromise = undefined;
        let problem = {}; try { problem = await response.json(); } catch (_) { /* Some errors have no body. */ }
        throw Object.assign(new Error(problem.detail || (response.status === 401 ? 'Please sign in to view your mailbox.' : 'That did not work. Please try again.')), {status: response.status});
      }
      return response.status === 204 ? null : await response.json();
    } finally { clearTimeout(timeout); }
  }
  const announce = () => window.dispatchEvent(new Event('sparkz:mailbox-changed'));
  function when(iso) {
    const date = new Date(iso);
    if (Number.isNaN(date.valueOf())) return '';
    const minutes = Math.round((Date.now() - date) / 60000);
    if (minutes < 1) return 'Just now';
    if (minutes < 60) return `${minutes} min ago`;
    if (minutes < 60 * 24) return `${Math.round(minutes / 60)} h ago`;
    return date.toLocaleDateString(undefined, {month: 'short', day: 'numeric', year: 'numeric'});
  }
  async function act(button, work, success) {
    const card = button.closest('.notice'), key = card.dataset.id;
    if (busy.has(key)) return;
    busy.add(key); card.querySelectorAll('button').forEach(b => { b.disabled = true; });
    const epoch = authRevision;
    try {
      await work();
      if (epoch !== authRevision) return;
      if (success) say(success);
      announce();
    } catch (error) {
      if (epoch === authRevision) say(error.status === 409 ? 'This request has already changed. Refreshing…' : error.message, true);
    } finally {
      busy.delete(key);
      if (epoch === authRevision) await load();
    }
  }
  // Following an alert's link counts as reading it. Never block navigation on that call;
  // modifier clicks (new tab) are left to the browser and don't mark the alert read.
  async function openRequests(event, row, href) {
    if (row.read || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    try { await Promise.race([api(`/api/notifications/${row.notificationId}/read`, {method: 'POST'}),
      new Promise(resolve => setTimeout(resolve, 1500))]); }
    catch (_) { /* Still go to Match requests. */ }
    location.assign(href);
  }
  function render(rows) {
    const list = byId('mailbox-list'), unread = rows.filter(row => !row.read).length;
    list.replaceChildren();
    byId('mailbox-summary').textContent = rows.length ? (unread ? `${unread} unread` : 'All caught up') : '';
    byId('mark-all').disabled = !unread;
    if (!rows.length) {
      const empty = element('div', '', 'empty');
      empty.append(element('p', 'Your mailbox is empty.'), element('p', 'Match requests and learning session invitations, and replies to yours, will show up here.'));
      list.append(empty); return;
    }
    for (const row of rows) {
      const card = element('article', '', `notice${row.read ? '' : ' unread'}`); card.dataset.id = row.notificationId;
      const dot = element('span', '', 'notice-dot'); dot.setAttribute('aria-hidden', 'true');
      const body = element('div', '', 'notice-body');
      if (!row.read) body.append(element('span', 'Unread', 'visually-hidden'));
      body.append(element('p', row.message || 'Update', 'notice-text'));
      const meta = element('p', '', 'notice-meta');
      const time = element('time', when(row.timeSent)); time.dateTime = row.timeSent; time.title = new Date(row.timeSent).toLocaleString();
      meta.append(time);
      if (row.status) meta.append(element('span', row.status, `chip chip-${row.status.toLowerCase()}`));
      const start = row.sessionStart ? new Date(row.sessionStart) : null;
      if (start && !Number.isNaN(start.valueOf())) {
        // Shown in the reader's own time zone, the same way the Sessions page shows it.
        const scheduled = element('span', `Session: ${start.toLocaleString(undefined, {weekday: 'short', month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit'})}`, 'notice-when');
        meta.append(scheduled);
      }
      body.append(meta);
      const actions = element('div', '', 'notice-actions');
      if (!row.read) {
        const button = element('button', 'Mark as read', 'quiet'); button.type = 'button';
        button.addEventListener('click', () => act(button, () => api(`/api/notifications/${row.notificationId}/read`, {method: 'POST'})));
        actions.append(button);
      }
      // The Mailbox only points the way: accepting/declining happens on Match requests or Sessions.
      const target = positiveId(row.matchRequestId) ? {page: '/matches.html', name: 'Match requests'}
        : positiveId(row.learningSessionId) ? {page: '/sessions.html', name: 'Sessions'} : null;
      if (target) {
        const tab = row.direction === 'outgoing' ? 'outgoing' : 'incoming';
        const link = element('a', `${row.canRespond ? 'Respond' : 'View'} in ${target.name} →`,
          `notice-link${row.canRespond ? ' respond' : ''}`);
        link.href = `${target.page}?${new URLSearchParams({direction: tab})}`;
        link.addEventListener('click', event => openRequests(event, row, link.href));
        actions.append(link);
      }
      card.append(dot, body, actions); list.append(card);
    }
  }
  async function load() {
    const current = ++loadRevision;
    byId('mailbox-list').setAttribute('aria-busy', 'true'); byId('mailbox-refresh').disabled = true;
    try {
      const rows = await api('/api/notifications');
      if (current !== loadRevision) return;
      if (!Array.isArray(rows) || !rows.every(row => row && positiveId(row.notificationId))) throw new Error('Your mailbox could not be read. Refresh to try again.');
      render(rows);
    } catch (error) {
      if (current !== loadRevision) return;
      byId('mailbox-list').replaceChildren(); byId('mailbox-summary').textContent = ''; byId('mark-all').disabled = true;
      say(error.message, true);
    } finally {
      if (current === loadRevision) { byId('mailbox-list').setAttribute('aria-busy', 'false'); byId('mailbox-refresh').disabled = false; }
    }
  }
  byId('mailbox-refresh').addEventListener('click', () => { say(''); load(); announce(); });
  byId('mark-all').addEventListener('click', async () => {
    byId('mark-all').disabled = true; const epoch = authRevision;
    try { await api('/api/notifications/read-all', {method: 'POST'}); if (epoch === authRevision) { say('Everything is marked as read.'); announce(); } }
    catch (error) { if (epoch === authRevision) say(error.message, true); }
    finally { if (epoch === authRevision) await load(); }
  });
  window.addEventListener('sparkz:auth-changed', () => {
    if (internalAuthEvent) return;
    authRevision++; busy.clear(); sessionPromise = undefined; say(''); load();
  });
  document.addEventListener('visibilitychange', () => { if (!document.hidden) load(); });
  load();
   // Automatically refresh mailbox notifications.
  setInterval(() => {
    if (!document.hidden &&
        busy.size === 0 &&
        !byId('mailbox-refresh').disabled) {
      load();
    }
  }, 5000);
})();
