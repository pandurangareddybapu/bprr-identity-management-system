import { User, UserManager, WebStorageStateStore } from 'oidc-client-ts';
import { create } from 'zustand';

export interface LoginConfig {
  tenantId: string | null;
  slug: string;
  name: string;
  issuer: string;
  clientId: string;
  selfRegistration: boolean;
}

export interface Me {
  id: string;
  displayName: string;
  username: string;
  email?: string;
  type: string;
}

interface AuthState {
  config: LoginConfig | null;
  manager: UserManager | null;
  user: User | null;
  me: Me | null;
  permissions: Set<string>;
  platformOperator: boolean;
  ready: boolean;
  accessToken: () => string | undefined;
  can: (...perms: string[]) => boolean;
  start: (slug: string, loginHint?: string, idpHint?: string) => Promise<void>;
  completeLogin: () => Promise<void>;
  restore: () => Promise<void>;
  setProfile: (me: Me | null, permissions: string[], operator: boolean) => void;
  reauthenticate: () => Promise<void>;
  logout: () => Promise<void>;
}

const SLUG_KEY = 'bprr.tenant';
const base = (import.meta.env.VITE_API_BASE_URL ?? '') + '/api/v1/public';

async function loadConfig(slug: string): Promise<LoginConfig> {
  const url = slug === 'platform' ? `${base}/platform/login-config` : `${base}/tenants/${encodeURIComponent(slug)}/login-config`;
  const res = await fetch(url, { headers: { Accept: 'application/json' } });
  if (!res.ok) {
    throw new Error(res.status === 404 ? 'Organisation not found or not active' : 'Sign-in is temporarily unavailable');
  }
  return (await res.json()) as LoginConfig;
}

function managerFor(config: LoginConfig): UserManager {
  return new UserManager({
    authority: config.issuer,
    client_id: config.clientId,
    redirect_uri: `${window.location.origin}/auth/callback`,
    post_logout_redirect_uri: `${window.location.origin}/`,
    response_type: 'code',
    scope: 'openid profile email',
    automaticSilentRenew: true,
    // Tokens live in sessionStorage (cleared with the tab) and are never put in URLs; the CSP blocks
    // third-party script. A backend-for-frontend is the documented option for stricter deployments.
    userStore: new WebStorageStateStore({ store: window.sessionStorage }),
  });
}

/** Authorization code flow with PKCE (S256) against the tenant's Keycloak realm. */
export const useAuth = create<AuthState>((set, getState) => ({
  config: null,
  manager: null,
  user: null,
  me: null,
  permissions: new Set(),
  platformOperator: false,
  ready: false,
  accessToken: () => {
    const u = getState().user;
    return u && !u.expired ? u.access_token : undefined;
  },
  can: (...perms) => perms.some((p) => getState().permissions.has(p)),
  start: async (slug, loginHint, idpHint) => {
    const config = await loadConfig(slug.trim().toLowerCase());
    const manager = managerFor(config);
    sessionStorage.setItem(SLUG_KEY, config.slug);
    set({ config, manager });
    const extraQueryParams: Record<string, string> = {};
    if (idpHint) extraQueryParams.kc_idp_hint = idpHint;
    await manager.signinRedirect({ login_hint: loginHint, extraQueryParams });
  },
  completeLogin: async () => {
    const slug = sessionStorage.getItem(SLUG_KEY);
    if (!slug) throw new Error('Sign-in session expired; please start again');
    const config = await loadConfig(slug);
    const manager = managerFor(config);
    const user = await manager.signinRedirectCallback();
    set({ config, manager, user });
  },
  restore: async () => {
    const slug = sessionStorage.getItem(SLUG_KEY);
    if (!slug) {
      set({ ready: true });
      return;
    }
    try {
      const config = await loadConfig(slug);
      const manager = managerFor(config);
      const user = await manager.getUser();
      manager.events.addUserLoaded((u) => set({ user: u }));
      manager.events.addSilentRenewError(() => set({ user: null }));
      set({ config, manager, user: user && !user.expired ? user : null, ready: true });
    } catch {
      set({ ready: true });
    }
  },
  setProfile: (me, permissions, operator) => set({ me, permissions: new Set(permissions), platformOperator: operator }),
  reauthenticate: async () => {
    const { manager } = getState();
    set({ user: null });
    if (manager) await manager.signinRedirect();
  },
  logout: async () => {
    const { manager } = getState();
    sessionStorage.removeItem(SLUG_KEY);
    set({ user: null, me: null, permissions: new Set() });
    if (manager) await manager.signoutRedirect();
    else window.location.assign('/');
  },
}));
