// Signed-in user's profile page. Uses the shared Supabase client from sparkz-auth.js, then loads GET /api/profiles/me with the access token.
// No session -> back to /login.html.
(() => {
  const msg = document.getElementById('profile-message');
  const card = document.getElementById('profile-card');
  let sb;

  function say(text, isError = false) {
    msg.textContent = text;
    msg.dataset.state = isError ? 'error' : 'info';
    msg.hidden = !text;
  }

  function render(profile, session) {
    const fullName = [profile?.firstName, profile?.lastName].filter(Boolean).join(' ');
    const name = fullName || profile?.username || session.user?.user_metadata?.full_name || 'Sparkz member';
    document.getElementById('profile-name').textContent = name;
    document.getElementById('profile-username').textContent = profile?.username ? '@' + profile.username : '';

    const avatar = document.getElementById('profile-avatar');
    const avatarUrl = profile?.avatarUrl || session.user?.user_metadata?.avatar_url;
    if (avatarUrl) {
      const img = document.createElement('img');
      img.src = avatarUrl;
      img.alt = '';
      img.referrerPolicy = 'no-referrer';
      avatar.replaceChildren(img);
    } else {
      avatar.textContent = Array.from(name.trim())[0]?.toLocaleUpperCase() || '?';
    }

    const fields = document.getElementById('profile-fields');
    fields.replaceChildren();
    const rows = [
      ['Email', profile?.email || session.user?.email],
      ['School', profile?.schoolName],
      ['Grade / year', profile?.gradeYear],
      ['Using Sparkz to', {student: 'Learn', teacher: 'Teach', both: 'Teach and learn'}[profile?.userType]],
      ['Time zone', profile?.timeZone],
    ];
    document.getElementById('profile-onboarding').hidden = Boolean(profile?.onboardingCompleted);
    for (const [label, value] of rows) {
      const dt = document.createElement('dt');
      dt.textContent = label;
      const dd = document.createElement('dd');
      dd.textContent = value || 'Not added yet';
      fields.append(dt, dd);
    }

    document.getElementById('profile-bio').textContent = profile
      ? (profile.bio || 'No introduction added yet.')
      : 'Your profile has not been set up yet. Complete your profile to get started.';

    say('');
    card.hidden = false;
  }

  async function init() {
    sb = await window.sparkzAuth?.client();
    if (!sb) { say('Your profile could not be loaded: sign-in is unavailable.', true); return; }

    const { data: { session }, error } = await sb.auth.getSession();
    if (error) { say(error.message, true); return; }
    if (!session) { window.location.replace('/login.html'); return; }

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 10000);
    try {
      const response = await fetch('/api/profiles/me', {
        cache: 'no-store',
        signal: controller.signal,
        headers: {
          Accept: 'application/json',
          'X-Requested-With': 'XMLHttpRequest',
          Authorization: 'Bearer ' + session.access_token,
        },
      });
      if (response.status === 401 || response.status === 403) {
        await sb.auth.signOut();
        window.location.replace('/login.html');
        return;
      }
      if (response.status === 404) { render(null, session); return; }
      if (!response.ok) throw new Error('Your profile could not be loaded (' + response.status + '). Please try again.');
      const profile = await response.json();
      if (!profile || typeof profile.userId !== 'string') throw new Error('Your profile could not be loaded. Please try again.');
      render(profile, session);
    } catch (e) {
      say(e?.name === 'AbortError' || e?.name === 'TypeError'
        ? 'Your profile could not be loaded. Check your connection and try again.'
        : (e?.message || 'Your profile could not be loaded. Please try again.'), true);
    } finally {
      clearTimeout(timeout);
    }
  }

  document.getElementById('profile-sign-out').addEventListener('click', async () => {
    if (sb) await sb.auth.signOut();
    window.location.assign('/login.html');
  });

  init();
})();
