import * as AuthSession from 'expo-auth-session';
import * as SecureStore from 'expo-secure-store';
import { create } from 'zustand';
import { configureApi } from '../api';
import { apiBaseUrl, CLIENT_ID, REDIRECT_URI } from '../config';
import { confirmPresence } from './biometrics';

export interface LoginConfig {
  tenantId: string | null;
  slug: string;
  name: string;
  issuer: string;
}

interface Stored {
  slug: string;
  issuer: string;
  name: string;
  refreshToken: string;
}

const STORE_KEY = 'bprr.session';
// Keychain/Keystore item only readable while the device is unlocked and never migrated to another device.
const SECURE = { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY };

interface SessionState {
  status: 'loading' | 'signedOut' | 'locked' | 'signedIn';
  tenant: { slug: string; name: string; issuer: string } | null;
  accessToken: string | null;
  expiresAt: number;
  error: string | null;
  restore: () => Promise<void>;
  unlock: () => Promise<void>;
  signIn: (slug: string, loginHint?: string) => Promise<void>;
  refresh: () => Promise<boolean>;
  signOut: () => Promise<void>;
}

async function loadConfig(slug: string): Promise<LoginConfig> {
  const res = await fetch(`${await apiBaseUrl()}/api/v1/public/tenants/${encodeURIComponent(slug)}/login-config`);
  if (res.status === 404) throw new Error('Organisation not found or not active');
  if (!res.ok) throw new Error('Sign-in is temporarily unavailable');
  return (await res.json()) as LoginConfig;
}

async function readStored(): Promise<Stored | null> {
  const raw = await SecureStore.getItemAsync(STORE_KEY, SECURE);
  return raw ? (JSON.parse(raw) as Stored) : null;
}

async function writeStored(s: Stored | null) {
  if (s) await SecureStore.setItemAsync(STORE_KEY, JSON.stringify(s), SECURE);
  else await SecureStore.deleteItemAsync(STORE_KEY, SECURE);
}

/**
 * OIDC authorization code flow with PKCE (S256) against the tenant's Keycloak realm using the public
 * `bprr-mobile` client. The refresh token is kept in the platform keystore; access tokens live only in memory.
 */
export const useSession = create<SessionState>((set, get) => ({
  status: 'loading',
  tenant: null,
  accessToken: null,
  expiresAt: 0,
  error: null,

  restore: async () => {
    const stored = await readStored();
    if (!stored) {
      set({ status: 'signedOut' });
      return;
    }
    set({ status: 'locked', tenant: { slug: stored.slug, name: stored.name, issuer: stored.issuer } });
    await get().unlock();
  },

  unlock: async () => {
    if (!(await confirmPresence('Unlock BPRR Identity'))) {
      set({ status: 'locked', error: null });
      return;
    }
    set({ status: (await get().refresh()) ? 'signedIn' : 'signedOut' });
  },

  signIn: async (slug, loginHint) => {
    set({ error: null });
    try {
      const config = await loadConfig(slug.trim().toLowerCase());
      const discovery = await AuthSession.fetchDiscoveryAsync(config.issuer);
      const request = new AuthSession.AuthRequest({
        clientId: CLIENT_ID,
        redirectUri: REDIRECT_URI,
        scopes: ['openid', 'profile', 'email'],
        responseType: AuthSession.ResponseType.Code,
        usePKCE: true,
        codeChallengeMethod: AuthSession.CodeChallengeMethod.S256,
        extraParams: loginHint ? { login_hint: loginHint } : undefined,
      });
      const result = await request.promptAsync(discovery);
      if (result.type !== 'success') {
        if (result.type === 'error') set({ error: result.error?.description ?? 'Sign-in failed' });
        return;
      }
      const tokens = await AuthSession.exchangeCodeAsync({
        clientId: CLIENT_ID,
        code: result.params.code ?? '',
        redirectUri: REDIRECT_URI,
        extraParams: { code_verifier: request.codeVerifier ?? '' },
      }, discovery);
      if (!tokens.refreshToken) throw new Error('The identity provider did not issue a refresh token');
      await writeStored({ slug: config.slug, issuer: config.issuer, name: config.name, refreshToken: tokens.refreshToken });
      set({
        status: 'signedIn',
        tenant: { slug: config.slug, name: config.name, issuer: config.issuer },
        accessToken: tokens.accessToken,
        expiresAt: Date.now() + (tokens.expiresIn ?? 60) * 1000,
      });
    } catch (e) {
      set({ error: e instanceof Error ? e.message : 'Sign-in failed' });
    }
  },

  refresh: async () => {
    const stored = await readStored();
    if (!stored) return false;
    try {
      const discovery = await AuthSession.fetchDiscoveryAsync(stored.issuer);
      const tokens = await AuthSession.refreshAsync({ clientId: CLIENT_ID, refreshToken: stored.refreshToken }, discovery);
      // Keycloak rotates refresh tokens; persist the new one immediately.
      if (tokens.refreshToken && tokens.refreshToken !== stored.refreshToken) {
        await writeStored({ ...stored, refreshToken: tokens.refreshToken });
      }
      set({ accessToken: tokens.accessToken, expiresAt: Date.now() + (tokens.expiresIn ?? 60) * 1000 });
      return true;
    } catch {
      await writeStored(null);
      set({ status: 'signedOut', accessToken: null, tenant: null });
      return false;
    }
  },

  signOut: async () => {
    const stored = await readStored();
    if (stored) {
      try {
        const discovery = await AuthSession.fetchDiscoveryAsync(stored.issuer);
        // Revoking the refresh token ends the Keycloak session for this app.
        await AuthSession.revokeAsync({ clientId: CLIENT_ID, token: stored.refreshToken,
          tokenTypeHint: AuthSession.TokenTypeHint.RefreshToken }, discovery);
      } catch {
        /* offline sign-out still clears the device */
      }
    }
    await writeStored(null);
    set({ status: 'signedOut', accessToken: null, tenant: null, expiresAt: 0 });
  },
}));

configureApi({
  baseUrl: apiBaseUrl,
  accessToken: async () => {
    const s = useSession.getState();
    if (s.accessToken && s.expiresAt - Date.now() > 30_000) return s.accessToken;
    if (s.status === 'signedIn' && (await s.refresh())) return useSession.getState().accessToken;
    return null;
  },
  onUnauthorized: () => useSession.getState().refresh(),
});
