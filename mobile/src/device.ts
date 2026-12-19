import * as Crypto from 'expo-crypto';
import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';
import { api } from './api';

const DEVICE_KEY = 'bprr.deviceKey';

/** Random per-install secret; only its SHA-256 hash is stored server-side. */
export async function deviceKey(): Promise<string> {
  let key = await SecureStore.getItemAsync(DEVICE_KEY, { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY });
  if (!key) {
    const bytes = await Crypto.getRandomBytesAsync(32);
    key = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
    await SecureStore.setItemAsync(DEVICE_KEY, key, { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY });
  }
  return key;
}

export interface RegisteredDevice {
  id: string;
  name: string;
  platform: string;
  trusted: boolean;
}

/** Registers (or refreshes last-seen for) this device with the identity platform after sign-in. */
export async function registerDevice(): Promise<RegisteredDevice> {
  const name = `${Platform.OS === 'ios' ? 'iPhone/iPad' : 'Android'} (${String(Platform.Version)})`;
  return api.post<RegisteredDevice>('/me/devices', { deviceKey: await deviceKey(), name, platform: Platform.OS });
}
