import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Text, View } from 'react-native';
import * as WebBrowser from 'expo-web-browser';
import { api, errorMessage, type Page } from '../../src/api';
import { useSession } from '../../src/auth/session';
import { Badge, Button, Card, ErrorText, fmt, Muted, Screen, styles, Title } from '../../src/ui';

interface Me { displayName: string; username: string; email?: string; mfaEnrolled: boolean; status: string }
interface Session { id: string; ipAddress: string; lastAccess: string; clients: string[] }
interface Device { id: string; name: string; platform: string; lastSeenAt: string; trusted: boolean; revokedAt?: string }
interface Notification { id: string; body: string; createdAt: string; readAt?: string }

export default function Account() {
  const qc = useQueryClient();
  const { tenant, signOut } = useSession();
  const me = useQuery({ queryKey: ['me-profile'], queryFn: () => api.get<Me>('/me') });
  const sessions = useQuery({ queryKey: ['sessions'], queryFn: () => api.get<Session[]>('/me/sessions') });
  const devices = useQuery({ queryKey: ['devices'], queryFn: () => api.get<Device[]>('/me/devices') });
  const notifications = useQuery({ queryKey: ['notifications'], queryFn: () => api.get<Page<Notification>>('/me/notifications?size=10') });
  const run = async (fn: () => Promise<unknown>) => {
    await fn();
    await qc.invalidateQueries();
  };
  const err = [me, sessions, devices].map((q) => q.error).find(Boolean);

  return (
    <Screen refreshing={me.isFetching} onRefresh={() => void qc.invalidateQueries()}>
      <ErrorText error={err ? errorMessage(err) : null} />
      {me.data && (
        <Card>
          <Title>{me.data.displayName}</Title>
          <Muted>{me.data.username}{me.data.email ? ` · ${me.data.email}` : ''}</Muted>
          <Badge value={me.data.status} />
          {!me.data.mfaEnrolled && <Text style={{ color: '#c62828' }}>Multi-factor authentication is not set up.</Text>}
          <Button label="Password, MFA & passkeys" kind="outline"
            onPress={() => void WebBrowser.openBrowserAsync(`${tenant?.issuer}/account/#/security/signingin`)} />
        </Card>
      )}

      <Title>Notifications</Title>
      {notifications.data?.items.length === 0 && <Muted>No notifications.</Muted>}
      {notifications.data?.items.map((n) => (
        <Card key={n.id}>
          <Text style={{ fontWeight: n.readAt ? '400' : '600' }}>{n.body}</Text>
          <Muted>{fmt(n.createdAt)}</Muted>
          {!n.readAt && <Button label="Mark read" kind="outline" onPress={() => void run(() => api.post(`/me/notifications/${n.id}/read`))} />}
        </Card>
      ))}

      <Title>Active sessions</Title>
      {sessions.data?.map((s) => (
        <Card key={s.id}>
          <Text>{s.clients.join(', ') || 'Session'}</Text>
          <Muted>{s.ipAddress} · last active {fmt(s.lastAccess)}</Muted>
          <Button label="End session" kind="outline" onPress={() => void run(() => api.del(`/me/sessions/${s.id}`))} />
        </Card>
      ))}

      <Title>Devices</Title>
      {devices.data?.map((d) => (
        <Card key={d.id}>
          <Text>{d.name}</Text>
          <Muted>last seen {fmt(d.lastSeenAt)}</Muted>
          <Badge value={d.revokedAt ? 'REVOKED' : d.trusted ? 'ACTIVE' : 'NOT TRUSTED'} />
          {!d.revokedAt && (
            <View style={styles.row}>
              {!d.trusted && <Button label="Trust" kind="outline" onPress={() => void run(() => api.post(`/me/devices/${d.id}/trust`))} />}
              <Button label="Revoke" kind="danger" onPress={() => void run(() => api.del(`/me/devices/${d.id}`))} />
            </View>
          )}
        </Card>
      ))}

      <Button label="Sign out everywhere" kind="danger"
        onPress={() => void api.post('/me/sessions/logout-all').finally(() => void signOut())} />
      <Button label="Sign out of this device" kind="outline" onPress={() => void signOut()} />
    </Screen>
  );
}
