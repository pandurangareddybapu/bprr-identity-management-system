import { useEffect, useState } from 'react';
import { Text, TextInput, View } from 'react-native';
import { useSession } from '../src/auth/session';
import { apiBaseUrl, setApiBaseUrl } from '../src/config';
import { Button, Card, ErrorText, Muted, Screen, styles, Title } from '../src/ui';

export default function Login() {
  const { status, tenant, error, signIn, unlock, signOut } = useSession();
  const [slug, setSlug] = useState(tenant?.slug ?? '');
  const [email, setEmail] = useState('');
  const [server, setServer] = useState('');
  const [showServer, setShowServer] = useState(false);
  const [busy, setBusy] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    void apiBaseUrl().then(setServer);
  }, []);

  if (status === 'locked') {
    return (
      <Screen>
        <Card>
          <Title>BPRR Identity is locked</Title>
          <Muted>{tenant?.name}</Muted>
          <Button label="Unlock" onPress={() => void unlock()} />
          <Button label="Sign out" kind="outline" onPress={() => void signOut()} />
        </Card>
      </Screen>
    );
  }

  return (
    <Screen>
      <View style={{ gap: 12, marginTop: 48 }}>
        <Title>Sign in to BPRR Identity</Title>
        <ErrorText error={localError ?? error} />
        <Text>Organisation</Text>
        <TextInput style={styles.input} value={slug} onChangeText={setSlug} autoCapitalize="none" autoCorrect={false}
          placeholder="e.g. acme" accessibilityLabel="Organisation" />
        <Text>Work email (optional)</Text>
        <TextInput style={styles.input} value={email} onChangeText={setEmail} autoCapitalize="none" keyboardType="email-address"
          placeholder="you@company.com" accessibilityLabel="Work email" />
        <Button label={busy ? 'Opening sign-in…' : 'Continue'} disabled={!slug.trim() || busy}
          onPress={async () => {
            setBusy(true);
            setLocalError(null);
            try {
              await signIn(slug, email || undefined);
            } finally {
              setBusy(false);
            }
          }} />
        <Muted>Passwords, MFA and passkeys are handled by your organisation&apos;s secure sign-in page.</Muted>
        <Button label={showServer ? 'Hide server settings' : 'Server settings'} kind="outline" onPress={() => setShowServer(!showServer)} />
        {showServer && (
          <Card>
            <Text>Server</Text>
            <TextInput style={styles.input} value={server} onChangeText={setServer} autoCapitalize="none" accessibilityLabel="Server" />
            <Button label="Save server" onPress={async () => {
              try {
                await setApiBaseUrl(server);
                setLocalError(null);
              } catch (e) {
                setLocalError(e instanceof Error ? e.message : 'Invalid server');
              }
            }} />
          </Card>
        )}
      </View>
    </Screen>
  );
}
