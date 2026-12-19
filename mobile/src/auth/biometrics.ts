import * as LocalAuthentication from 'expo-local-authentication';

/** Whether the device has enrolled biometrics or a device passcode usable for local confirmation. */
export async function biometricsAvailable(): Promise<boolean> {
  return (await LocalAuthentication.hasHardwareAsync()) && (await LocalAuthentication.isEnrolledAsync());
}

/**
 * Local user-presence check (Face ID / fingerprint / device passcode). This protects the stored session on a
 * shared or stolen device; it does not replace server-side authentication.
 */
export async function confirmPresence(reason: string): Promise<boolean> {
  if (!(await biometricsAvailable())) return true;
  const result = await LocalAuthentication.authenticateAsync({
    promptMessage: reason,
    cancelLabel: 'Cancel',
    disableDeviceFallback: false,
  });
  return result.success;
}
