// The window.sparkzAuth adapter that sparkz-shell.js and the page scripts (availability,
// matches, discovery, sessions) call. Backed by ONE Supabase client per page, so the
// signed-in session (kept by supabase-js in localStorage) is recognised on every page.
//
// Load order on every page (all `defer`, so they run in this order):
//   supabase-js CDN  ->  /sparkz-auth.js  ->  /sparkz-shell.js  ->  page script
//
// If Supabase is not configured (e.g. the local demo profile), getAccessToken() returns
// null and the page scripts fall back to their existing local sign-in.
(() => {
  const ready = (async () => {
    if (!window.supabase?.createClient) return null;
    const res = await fetch('/api/config', {headers: {Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest'}});
    if (!res.ok) return null;
    const cfg = await res.json();
    if (!cfg?.supabaseUrl || !cfg?.supabaseKey) return null;
    const client = window.supabase.createClient(cfg.supabaseUrl, cfg.supabaseKey, {auth: {flowType: 'pkce'}});
    client.auth.onAuthStateChange(event => {
      if (event === 'SIGNED_IN' || event === 'SIGNED_OUT' || event === 'TOKEN_REFRESHED') {
        window.dispatchEvent(new Event('sparkz:auth-changed'));
      }
    });
    return client;
  })().catch(() => null);

  async function requireClient() {
    const client = await ready;
    if (!client) throw new Error('Sign-in is not available yet. Please try again later.');
    return client;
  }

  window.sparkzAuth = {
    /** Resolves to the shared Supabase client, or null if sign-in is not configured. */
    client: () => ready,

    async getSession() {
      const client = await ready;
      if (!client) return null;
      const {data, error} = await client.auth.getSession();
      return error ? null : data.session;
    },

    async getAccessToken() {
      return (await this.getSession())?.access_token ?? null;
    },

    /** With {email, password}: password sign-in. Without: Google sign-in (redirects away). */
    async signIn(credentials) {
      const client = await requireClient();
      if (credentials?.email) {
        const {data, error} = await client.auth.signInWithPassword(credentials);
        return {data, error};
      }
      const {data, error} = await client.auth.signInWithOAuth({
        provider: 'google',
        options: {redirectTo: location.origin + '/login.html'},
      });
      return {data, error};
    },

    async signOut() {
      const client = await requireClient();
      const {error} = await client.auth.signOut();
      if (error) throw error;
    },
  };
})();
