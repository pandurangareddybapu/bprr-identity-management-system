import * as AuthSession from 'expo-auth-session';
import * as LocalAuthentication from 'expo-local-authentication';
import * as SecureStore from 'expo-secure-store';

jest.mock('expo-secure-store', () => {
  const store = new Map<string, string>();
  return {
    WHEN_UNLOCKED_THIS_DEVICE_ONLY: 'wutdo',
    getItemAsync: jest.fn(async (k: string) => store.get(k) ?? null),
    setItemAsync: jest.fn(async (k: string, v: string) => void store.set(k, v)),
    deleteItemAsync: jest.fn(async (k: string) => void store.delete(k)),
    __store: store,
  };
});
jest.mock('expo-local-authentication', () => ({
  hasHardwareAsync: jest.fn(async () => true),
  isEnrolledAsync: jest.fn(async () => true),
  authenticateAsync: jest.fn(async () => ({ success: true })),
}));
jest.mock('expo-auth-session', () => {
  const promptAsync = jest.fn();
  return {
    ResponseType: { Code: 'code' },
    CodeChallengeMethod: { S256: 'S256' },
    TokenTypeHint: { RefreshToken: 'refresh_token' },
    fetchDiscoveryAsync: jest.fn(async () => ({ tokenEndpoint: 'https://kc/token' })),
    AuthRequest: jest.fn().mockImplementation((config) => ({ config, codeVerifier: 'verifier-123', promptAsync })),
    exchangeCodeAsync: jest.fn(),
    refreshAsync: jest.fn(),
    revokeAsync: jest.fn(async () => true),
    __promptAsync: promptAsync,
  };
});

import { useSession } from '../src/auth/session';

const store = (SecureStore as unknown as { __store: Map<string, string> }).__store;
const promptAsync = (AuthSession as unknown as { __promptAsync: jest.Mock }).__promptAsync;

beforeEach(() => {
  store.clear();
  jest.clearAllMocks();
  useSession.setState({ status: 'signedOut', tenant: null, accessToken: null, expiresAt: 0, error: null });
  globalThis.fetch = jest.fn(async () => new Response(JSON.stringify({ tenantId: 't1', slug: 'acme', name: 'Acme',
    issuer: 'https://kc/realms/t-acme' }), { status: 200 })) as jest.Mock;
});

describe('session', () => {
  it('signs in with PKCE S256 and keeps only the refresh token in the device keystore', async () => {
    promptAsync.mockResolvedValue({ type: 'success', params: { code: 'abc' } });
    (AuthSession.exchangeCodeAsync as jest.Mock).mockResolvedValue({ accessToken: 'at', refreshToken: 'rt', expiresIn: 300 });

    await useSession.getState().signIn(' ACME ', 'ada@acme.io');

    const config = (AuthSession.AuthRequest as unknown as jest.Mock).mock.calls[0][0];
    expect(config).toMatchObject({ clientId: 'bprr-mobile', usePKCE: true, codeChallengeMethod: 'S256',
      redirectUri: 'tech.bprr.iam:/oauthredirect', extraParams: { login_hint: 'ada@acme.io' } });
    expect(AuthSession.exchangeCodeAsync).toHaveBeenCalledWith(expect.objectContaining({
      code: 'abc', extraParams: { code_verifier: 'verifier-123' } }), expect.anything());
    expect(useSession.getState()).toMatchObject({ status: 'signedIn', accessToken: 'at' });
    const saved = JSON.parse(store.get('bprr.session')!);
    expect(saved).toEqual({ slug: 'acme', issuer: 'https://kc/realms/t-acme', name: 'Acme', refreshToken: 'rt' });
    expect(JSON.stringify(saved)).not.toContain('"at"');
    expect(SecureStore.setItemAsync).toHaveBeenCalledWith('bprr.session', expect.any(String), { keychainAccessible: 'wutdo' });
  });

  it('reports unknown organisations without opening the browser', async () => {
    globalThis.fetch = jest.fn(async () => new Response('{}', { status: 404 })) as jest.Mock;
    await useSession.getState().signIn('nope');
    expect(useSession.getState().error).toBe('Organisation not found or not active');
    expect(promptAsync).not.toHaveBeenCalled();
  });

  it('requires biometric unlock before using a stored session and persists rotated refresh tokens', async () => {
    store.set('bprr.session', JSON.stringify({ slug: 'acme', issuer: 'https://kc/realms/t-acme', name: 'Acme', refreshToken: 'rt1' }));
    (AuthSession.refreshAsync as jest.Mock).mockResolvedValue({ accessToken: 'at2', refreshToken: 'rt2', expiresIn: 300 });

    (LocalAuthentication.authenticateAsync as jest.Mock).mockResolvedValueOnce({ success: false });
    await useSession.getState().restore();
    expect(useSession.getState().status).toBe('locked');
    expect(AuthSession.refreshAsync).not.toHaveBeenCalled();

    await useSession.getState().unlock();
    expect(useSession.getState()).toMatchObject({ status: 'signedIn', accessToken: 'at2' });
    expect(JSON.parse(store.get('bprr.session')!).refreshToken).toBe('rt2');
  });

  it('clears the device when the refresh token is rejected', async () => {
    store.set('bprr.session', JSON.stringify({ slug: 'acme', issuer: 'i', name: 'Acme', refreshToken: 'revoked' }));
    (AuthSession.refreshAsync as jest.Mock).mockRejectedValue(new Error('invalid_grant'));
    expect(await useSession.getState().refresh()).toBe(false);
    expect(store.has('bprr.session')).toBe(false);
    expect(useSession.getState().status).toBe('signedOut');
  });

  it('revokes the refresh token at Keycloak on sign-out', async () => {
    store.set('bprr.session', JSON.stringify({ slug: 'acme', issuer: 'i', name: 'Acme', refreshToken: 'rt' }));
    await useSession.getState().signOut();
    expect(AuthSession.revokeAsync).toHaveBeenCalledWith(expect.objectContaining({ token: 'rt', tokenTypeHint: 'refresh_token' }), expect.anything());
    expect(store.has('bprr.session')).toBe(false);
  });
});
