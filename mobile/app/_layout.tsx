import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Stack, useRouter, useSegments } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import * as WebBrowser from 'expo-web-browser';
import { useEffect, useRef } from 'react';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { useSession } from '../src/auth/session';
import { registerDevice } from '../src/device';
import { Loading } from '../src/ui';

WebBrowser.maybeCompleteAuthSession();

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 15_000 } } });

/** Routes signed-out and locked users to the sign-in screen; registers the device once signed in. */
function AuthGate() {
  const status = useSession((s) => s.status);
  const restore = useSession((s) => s.restore);
  const segments = useSegments();
  const router = useRouter();
  const registered = useRef(false);

  useEffect(() => {
    void restore();
  }, [restore]);

  useEffect(() => {
    if (status === 'loading') return;
    const inLogin = segments[0] === 'login';
    if (status !== 'signedIn' && !inLogin) router.replace('/login');
    if (status === 'signedIn' && inLogin) router.replace('/');
    if (status === 'signedIn' && !registered.current) {
      registered.current = true;
      registerDevice().catch(() => { registered.current = false; });
    }
    if (status === 'signedOut') registered.current = false;
  }, [status, segments, router]);

  if (status === 'loading') return <Loading />;
  return (
    <Stack>
      <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
      <Stack.Screen name="login" options={{ headerShown: false }} />
    </Stack>
  );
}

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <QueryClientProvider client={queryClient}>
        <StatusBar style="auto" />
        <AuthGate />
      </QueryClientProvider>
    </SafeAreaProvider>
  );
}
