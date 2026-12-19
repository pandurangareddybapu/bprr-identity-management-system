import Constants from 'expo-constants';
import * as SecureStore from 'expo-secure-store';

interface Extra {
  apiBaseUrl: string;
  clientId: string;
  redirectUri: string;
}

const extra = (Constants.expoConfig?.extra ?? {}) as Partial<Extra>;

export const CLIENT_ID = extra.clientId ?? 'bprr-mobile';
/** Must exactly match the redirect URI registered on the bprr-mobile client in every tenant realm. */
export const REDIRECT_URI = extra.redirectUri ?? 'tech.bprr.iam:/oauthredirect';
const DEFAULT_API = extra.apiBaseUrl ?? 'https://iam.bprr.tech';
const SERVER_KEY = 'bprr.server';

/** The API origin can be changed on the sign-in screen (e.g. for a staging environment). */
export async function apiBaseUrl(): Promise<string> {
  return (await SecureStore.getItemAsync(SERVER_KEY)) ?? DEFAULT_API;
}

export async function setApiBaseUrl(url: string): Promise<void> {
  const clean = url.trim().replace(/\/+$/, '');
  if (!/^https:\/\/[^\s/]+/.test(clean) && !/^http:\/\/(localhost|10\.0\.2\.2|127\.0\.0\.1)(:\d+)?$/.test(clean)) {
    throw new Error('The server must use https (plain http is only allowed for local development).');
  }
  await SecureStore.setItemAsync(SERVER_KEY, clean);
}

export const defaultApiBaseUrl = DEFAULT_API;
