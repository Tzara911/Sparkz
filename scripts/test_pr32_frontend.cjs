/* Run only against the disposable local-profile app; see docs/pr32-frontend.md. */
const {chromium, request} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const target = new URL(process.env.SPARKZ_BASE_URL || 'http://127.0.0.1:8080');
assert.ok(target.protocol === 'http:' && ['127.0.0.1', 'localhost', '[::1]'].includes(target.hostname), 'Use an isolated loopback local-profile app.');
const root = target.origin, user = '00000000-0000-0000-0000-000000000001';
const credentials = {username: user, password: process.env.SPARKZ_LOCAL_PASSWORD || 'local-demo'};
const output = process.env.SPARKZ_BROWSER_ARTIFACTS || '/tmp/sparkz-pr32-browser';
fs.mkdirSync(output, {recursive: true});
const result = {checks: [], errors: [], viewports: []};
const avail = '/api/profiles/me/availability';
const delay = () => new Promise(resolve => setTimeout(resolve, 100));
let browser, api, csrf;
async function state() { const r = await api.get(avail); assert.equal(r.status(), 200); return r.json(); }
async function change(method, endpoint, data) {
  const r = await api.fetch(endpoint, {method, data, headers: {[csrf.csrfHeader]: csrf.csrfToken}});
  assert.ok(r.ok(), `${method} ${endpoint}: ${r.status()} ${await r.text()}`);
  return r.status() === 204 ? null : r.json();
}
async function seed() {
  for (const s of (await state()).slots) await change('DELETE', `${avail}/slots/${s.slotId}`);
  await change('PUT', `${avail}/days`, {days: [1, 3, 5]});
  await change('POST', `${avail}/slots`, {dayOfWeek: 1, startTime: '09:00', endTime: '11:00'});
  await change('POST', `${avail}/slots`, {dayOfWeek: 3, startTime: '13:00', endTime: '15:00'});
}
async function open({auth = true, route, url = '/availability.html'} = {}) {
  const c = await browser.newContext({...(auth ? {httpCredentials: credentials} : {}), viewport: {width: 1440, height: 1000}, locale: 'en-US', timezoneId: 'Pacific/Auckland'});
  if (route) await route(c);
  const p = await c.newPage(); p.on('pageerror', e => result.errors.push(e.message));
  if (auth) await p.goto(root + '/api/match-session');
  await p.goto(root + url, {waitUntil: 'domcontentloaded'});
  return {c, p};
}
async function loaded(p) { await p.locator('#slot-save:not(:disabled)').waitFor(); }
const day = (p, n) => p.locator('.day-choice').filter({has: p.locator(`input[value="${n}"]`)});
async function fillSlot(p, n = '5', start = '10:00', end = '12:00') {
  await p.locator('#slot-day').selectOption(n); await p.locator('#slot-start').fill(start); await p.locator('#slot-end').fill(end);
}
async function openLogin({configured = true, signedIn = false, profileStatus = 200} = {}) {
  return open({auth: false, url: '/login.html', route: async c => {
    // Control the provider boundary while exercising the real Sparkz login scripts.
    await c.route('https://cdn.jsdelivr.net/**/supabase.js', r => r.fulfill({contentType: 'application/javascript', body: ''}));
    await c.route('**/api/config', r => r.fulfill({json: configured ? {supabaseUrl: 'https://example.invalid', supabaseKey: 'fixture'} : {}}));
    await c.addInitScript(signedIn => {
      const session = signedIn ? {access_token: 'browser-test-token', user: {email: 'review@example.test'}} : null;
      window.supabase = {createClient: () => ({auth: {
        onAuthStateChange() {},
        getSession: async () => ({data: {session}}),
        signInWithOAuth: async request => {
          window.googleRequest = request;
          return {error: {message: 'Provider declined sign-in'}};
        }
      }})};
    }, signedIn);
    await c.route('**/api/profiles/me', r => {
      if (r.request().headers().authorization !== 'Bearer browser-test-token') return r.fulfill({status: 401, json: {}});
      return r.fulfill({status: profileStatus, json: profileStatus === 200 ? {userId: user, onboardingCompleted: true} : {}});
    });
  }});
}
async function check(name, fn) { await fn(); result.checks.push(name); console.log('PASS ' + name); }
(async () => {
  browser = await chromium.launch({...(process.env.SPARKZ_CHROMIUM ? {executablePath: process.env.SPARKZ_CHROMIUM} : {}), headless: true, args: ['--no-sandbox']});
  api = await request.newContext({baseURL: root, httpCredentials: credentials});
  const session = await api.get('/api/match-session'); assert.equal(session.status(), 200, 'The local-only demo helper must be available.');
  csrf = await session.json(); assert.equal(csrf.userId, user); assert.ok(csrf.csrfHeader && csrf.csrfToken);
  await check('Delayed initial read blocks all writes and preserves existing slots', async () => {
    await seed(); let release, captured, writes = 0;
    const gate = new Promise(r => release = r), seen = new Promise(r => captured = r);
    const {c, p} = await open({route: async c => { await c.route('**/api/profiles/me/availability', async r => {
      // route.fetch uses a separate HTTP client; forward the disposable actor's identity.
      const response = await r.fetch({headers: {...await r.request().allHeaders(),
        Authorization: 'Basic ' + Buffer.from(`${credentials.username}:${credentials.password}`).toString('base64')}});
      const body = await response.body(); captured(); await gate; await r.fulfill({response, body});
    }); }});
    try {
      p.on('request', r => { if (r.method() !== 'GET' && r.url().includes(avail)) writes++; }); await seen;
      assert.equal(await p.getByRole('button', {name: 'Save my days'}).isDisabled(), true);
      assert.equal(await p.locator('#slot-save').isDisabled(), true);
      await p.evaluate(() => { document.querySelector('.day-choice input[value="3"]').checked = true; document.querySelector('#days-form').dispatchEvent(new Event('submit', {bubbles: true, cancelable: true})); });
      await delay(); assert.equal(writes, 0); assert.equal((await state()).slots.length, 2);
      release(); await loaded(p); assert.equal(await p.locator('.day-choice input:checked').count(), 3);
      assert.ok((await p.locator('#availability-time-zone').textContent()).includes('America/Chicago'));
    } finally { release(); await c.close(); }
  });
  await check('Failed or malformed initial read requires a successful retry before editing', async () => {
    for (const malformed of [false, true]) {
      let fail = true; const {c, p} = await open({route: async c => { await c.route('**/api/profiles/me/availability', r => fail
        ? r.fulfill({status: malformed ? 200 : 503, contentType: 'application/json', body: malformed ? '{"days":null,"slots":[]}' : '{"detail":"Temporarily unavailable"}'}) : r.continue()); }});
      try {
        await p.getByRole('button', {name: 'Retry loading'}).waitFor(); assert.equal(await p.locator('#slot-save').isDisabled(), true);
        fail = false; await p.getByRole('button', {name: 'Retry loading'}).click(); await loaded(p); assert.equal(await p.locator('.slot-item').count(), 2);
      } finally { await c.close(); }
    }
  });
  await check('Deleting days confirms and clears only deleted active edits; valid drafts survive', async () => {
    await seed(); const {c, p} = await open();
    try {
      await loaded(p); await p.locator('.slot-item').filter({hasText: 'Monday'}).getByRole('button', {name: 'Edit', exact: true}).click();
      const id = await p.locator('#slot-id').inputValue(); await p.locator('#slot-start').fill('08:00');
      await p.getByRole('button', {name: 'Save my days'}).click(); await p.locator('#days-message').filter({hasText: 'have been saved'}).waitFor();
      assert.equal(await p.locator('#slot-id').inputValue(), id); assert.equal(await p.locator('#slot-start').inputValue(), '08:00'); assert.equal(await p.locator('#slot-day').inputValue(), '1');
      await day(p, 1).click(); p.once('dialog', d => d.dismiss()); await p.getByRole('button', {name: 'Save my days'}).click(); assert.ok((await state()).days.includes(1));
      p.once('dialog', d => d.accept()); await p.getByRole('button', {name: 'Save my days'}).click(); await p.locator('#days-message').filter({hasText: 'have been saved'}).waitFor();
      assert.equal(await p.locator('#slot-id').inputValue(), ''); assert.ok((await p.locator('#slot-save').textContent()).includes('Add time slot'));
      await fillSlot(p, '3', '10:00', '11:00'); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Time slot added.'}).waitFor(); assert.equal((await state()).slots.length, 2);
      const row = p.locator('.slot-item').first(); await row.getByRole('button', {name: 'Edit', exact: true}).click();
      p.once('dialog', d => d.accept()); await row.getByRole('button', {name: 'Remove', exact: true}).click(); await p.locator('#slot-message').filter({hasText: 'Time slot removed.'}).waitFor(); assert.equal(await p.locator('#slot-id').inputValue(), '');
    } finally { await c.close(); }
  });
  await check('A slot deleted in another context refreshes after 404 and permits a new slot', async () => {
    await seed(); const {c, p} = await open();
    try {
      await loaded(p); await p.locator('.slot-item').filter({hasText: 'Monday'}).getByRole('button', {name: 'Edit', exact: true}).click();
      const id = await p.locator('#slot-id').inputValue(); await change('DELETE', `${avail}/slots/${id}`);
      await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'has been refreshed'}).waitFor(); assert.equal(await p.locator('#slot-id').inputValue(), '');
      await fillSlot(p, '1', '09:00', '11:00'); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Time slot added.'}).waitFor(); assert.equal((await state()).slots.length, 2);
    } finally { await c.close(); }
  });
  await check('One in-flight mutation locks every form and blocks duplicate submissions', async () => {
    await seed(); let release, captured, posts = 0, dayWrites = 0;
    const gate = new Promise(r => release = r), seen = new Promise(r => captured = r);
    const {c, p} = await open({route: async c => { await c.route('**/api/profiles/me/availability/slots', async r => {
      if (r.request().method() === 'POST') { posts++; captured(); await gate; } await r.continue();
    }); }});
    try {
      await loaded(p); p.on('request', r => { if (r.method() === 'PUT' && r.url().endsWith('/availability/days')) dayWrites++; });
      await fillSlot(p); await p.locator('#slot-save').click(); await seen;
      assert.equal(await p.getByRole('button', {name: 'Save my days'}).isDisabled(), true); assert.equal(await p.locator('.slot-actions button').first().isDisabled(), true);
      await p.evaluate(() => { for (const id of ['slot-form', 'slot-form', 'days-form']) document.getElementById(id).dispatchEvent(new Event('submit', {bubbles: true, cancelable: true})); });
      await delay(); assert.equal(posts, 1); assert.equal(dayWrites, 0); release();
      await p.locator('#slot-message').filter({hasText: 'Time slot added.'}).waitFor(); assert.equal((await state()).slots.length, 3);
    } finally { release(); await c.close(); }
  });
  await check('A saved write followed by refresh failure is not reported as an unsaved write', async () => {
    await seed(); const {c, p} = await open(); let fail = true, posts = 0;
    try {
      await loaded(p); p.on('request', r => { if (r.method() === 'POST' && r.url().endsWith('/availability/slots')) posts++; });
      await c.route('**/api/profiles/me/availability', r => fail ? r.fulfill({status: 503, contentType: 'application/json', body: '{}'}) : r.continue());
      await fillSlot(p); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Your change was saved'}).waitFor();
      assert.equal((await state()).slots.length, 3); assert.equal(await p.locator('#slot-save').isDisabled(), true);
      await p.evaluate(() => document.querySelector('#slot-form').dispatchEvent(new Event('submit', {bubbles: true, cancelable: true}))); await delay(); assert.equal(posts, 1);
      fail = false; await p.getByRole('button', {name: 'Retry loading'}).click(); await loaded(p); assert.equal(await p.locator('.slot-item').count(), 3); assert.equal(posts, 1);
    } finally { await c.close(); }
  });
  await check('Invalid local times and rejected server validation preserve an editable form', async () => {
    await seed(); const {c, p} = await open(); let reject = true, posts = 0;
    try {
      await loaded(p); await c.route('**/api/profiles/me/availability/slots', r => {
        if (r.request().method() === 'POST') { posts++; if (reject) return r.fulfill({status: 400, contentType: 'application/json', body: '{"detail":"Choose a valid time window"}'}); }
        return r.continue();
      });
      await fillSlot(p, '5', '12:00', '10:00'); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'end time must be later'}).waitFor(); assert.equal(posts, 0);
      await p.locator('#slot-end').fill('13:00'); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Choose a valid time window'}).waitFor(); assert.equal(await p.locator('#slot-start').inputValue(), '12:00'); assert.equal(await p.locator('#slot-save').isEnabled(), true);
      reject = false; await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Time slot added.'}).waitFor();
    } finally { await c.close(); }
  });
  await check('Anonymous access cannot mutate availability; demo changes stay in demo storage', async () => {
    const anon = await open({auth: false}); try {
      await anon.p.getByRole('button', {name: 'Retry loading'}).waitFor(); assert.equal(await anon.p.locator('#slot-save').isDisabled(), true);
    } finally { await anon.c.close(); }
    const {c, p} = await open({auth: false, url: '/availability.html?demo=1'}); let writes = 0;
    try {
      p.on('request', r => { if (r.url().includes(avail) && r.method() !== 'GET') writes++; });
      await loaded(p); assert.equal(await p.locator('.slot-item').count(), 3); await fillSlot(p, '1', '15:00', '16:00'); await p.locator('#slot-save').click(); await p.locator('#slot-message').filter({hasText: 'Time slot added.'}).waitFor();
      await p.reload(); await loaded(p); assert.equal(await p.locator('.slot-item').count(), 4); assert.equal(writes, 0);
    } finally { await c.close(); }
  });
  await check('Google is the only sign-in option, including when the provider is unavailable', async () => {
    const {c, p} = await openLogin({configured: false});
    try {
      await p.getByRole('status').filter({hasText: 'Google sign-in is unavailable'}).waitFor();
      const google = p.getByRole('button', {name: 'Continue with Google'});
      assert.ok(await google.isVisible());
      assert.ok(await google.isDisabled());
      assert.equal(await p.locator('form, input, button[type=submit]').count(), 0);
      assert.equal(await p.getByText('or', {exact: true}).count(), 0);
    } finally { await c.close(); }
  });
  await check('Google sign-in requests the Login callback and displays provider errors', async () => {
    const {c, p} = await openLogin();
    try {
      await p.evaluate(() => window.sparkzAuth.client().then(() => true));
      const google = p.getByRole('button', {name: 'Continue with Google'});
      await google.click();
      await p.getByRole('status').filter({hasText: 'Provider declined sign-in'}).waitFor();
      assert.deepEqual(await p.evaluate(() => window.googleRequest), {
        provider: 'google', options: {redirectTo: root + '/login.html'}
      });
      assert.equal(p.url(), root + '/login.html');
      assert.ok(await google.isEnabled());
    } finally { await c.close(); }
  });
  await check('Rejected or unavailable profile verification keeps Google users on Login', async () => {
    for (const profileStatus of [401, 503]) {
      const {c, p} = await openLogin({signedIn: true, profileStatus});
      try {
        await p.getByRole('status').filter({hasText: String(profileStatus)}).waitFor();
        assert.equal(p.url(), root + '/login.html');
      } finally { await c.close(); }
    }
  });
  await check('A Google user with an existing or missing profile reaches the Profile page', async () => {
    for (const profileStatus of [200, 404]) {
      const {c, p} = await openLogin({signedIn: true, profileStatus});
      try { await p.waitForURL(root + '/profile.html'); }
      finally { await c.close(); }
    }
  });
  await check('Approved primary tabs, profile menu and responsive availability layout remain intact', async () => {
    await seed(); const {c, p} = await open();
    try {
      await loaded(p); assert.deepEqual(await p.locator('.primary-nav > *').allTextContents(), ['Home', 'Browse', 'Match requests', 'Sessions']);
      for (const width of [1440, 1280, 1100, 1024, 1000, 900, 768, 600, 480, 390, 375, 320]) {
        await p.setViewportSize({width, height: 1000}); const m = await p.evaluate(() => ({width: innerWidth, scrollWidth: document.documentElement.scrollWidth})); result.viewports.push(m); assert.ok(m.scrollWidth <= width, 'Overflow at ' + width);
        if (width === 390) await p.screenshot({path: path.join(output, 'availability-mobile.png'), fullPage: true});
      }
      await p.setViewportSize({width: 1440, height: 1100}); await p.screenshot({path: path.join(output, 'availability-desktop.png'), fullPage: true});
      await p.getByRole('button', {name: 'Profile menu', exact: true}).click(); await p.getByRole('menuitem', {name: 'Manage availability', exact: true}).waitFor();
    } finally { await c.close(); }
  });
  assert.deepEqual(result.errors, []); console.log(`Completed ${result.checks.length} frontend regression checks.`);
})().catch(error => { result.failure = error.stack; console.error(error); process.exitCode = 1; }).finally(async () => {
  fs.writeFileSync(path.join(output, 'results.json'), JSON.stringify(result, null, 2)); if (api) await api.dispose(); if (browser) await browser.close();
});
