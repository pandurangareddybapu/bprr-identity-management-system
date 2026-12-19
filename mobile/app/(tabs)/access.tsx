import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Pressable, Text, TextInput } from 'react-native';
import { api, errorMessage, type Page } from '../../src/api';
import { Badge, Button, Card, ErrorText, fmt, Loading, Muted, Screen, styles, Title } from '../../src/ui';

interface Me { id: string }
interface Assignment { id: string; roleName: string; source: string; validUntil?: string; privileged: boolean }
interface Role { id: string; name: string; description?: string; privileged: boolean }
interface Request { id: string; status: string; createdAt: string; outcomeComment?: string; items: { roleName: string }[] }

export default function Access() {
  const qc = useQueryClient();
  const me = useQuery({ queryKey: ['me'], queryFn: () => api.get<Me>('/me') });
  const assignments = useQuery({ queryKey: ['assignments'], enabled: !!me.data,
    queryFn: () => api.get<Assignment[]>(`/identities/${me.data!.id}/assignments`) });
  const requests = useQuery({ queryKey: ['requests'], queryFn: () => api.get<Page<Request>>('/access-requests/mine?size=20') });
  const [requesting, setRequesting] = useState(false);

  return (
    <Screen refreshing={assignments.isFetching} onRefresh={() => { void assignments.refetch(); void requests.refetch(); }}>
      <ErrorText error={assignments.error ? errorMessage(assignments.error) : null} />
      <Button label={requesting ? 'Close request form' : 'Request access'} kind={requesting ? 'outline' : 'primary'}
        onPress={() => setRequesting(!requesting)} />
      {requesting && <RequestForm onDone={() => { setRequesting(false); void qc.invalidateQueries({ queryKey: ['requests'] }); }} />}
      <Title>Roles I hold</Title>
      {assignments.isLoading && <Loading />}
      {assignments.data?.length === 0 && <Muted>You hold no roles yet.</Muted>}
      {assignments.data?.map((a) => (
        <Card key={a.id}>
          <Text style={{ fontWeight: '600' }}>{a.roleName}</Text>
          <Muted>via {a.source.replaceAll('_', ' ').toLowerCase()} · expires {fmt(a.validUntil)}</Muted>
          {a.privileged && <Badge value="HIGH" />}
        </Card>
      ))}
      <Title>My requests</Title>
      {requests.data?.items.length === 0 && <Muted>No requests.</Muted>}
      {requests.data?.items.map((r) => (
        <Card key={r.id}>
          <Text>{r.items.map((i) => i.roleName).join(', ')}</Text>
          <Badge value={r.status} />
          <Muted>{fmt(r.createdAt)}{r.outcomeComment ? ` · ${r.outcomeComment}` : ''}</Muted>
        </Card>
      ))}
    </Screen>
  );
}

function RequestForm({ onDone }: { onDone: () => void }) {
  const catalog = useQuery({ queryKey: ['requestable'], queryFn: () => api.get<Role[]>('/roles/requestable') });
  const [selected, setSelected] = useState<string[]>([]);
  const [justification, setJustification] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  return (
    <Card>
      <ErrorText error={error} />
      {catalog.data?.length === 0 && <Muted>No roles are currently requestable.</Muted>}
      {catalog.data?.map((r) => {
        const on = selected.includes(r.id);
        return (
          <Pressable key={r.id} accessibilityRole="checkbox" accessibilityState={{ checked: on }}
            onPress={() => setSelected((s) => (on ? s.filter((x) => x !== r.id) : [...s, r.id]))}
            style={[styles.card, on && { borderColor: '#0b4f8a', borderWidth: 2 }]}>
            <Text style={{ fontWeight: '600' }}>{r.name}{r.privileged ? ' (privileged)' : ''}</Text>
            {r.description ? <Muted>{r.description}</Muted> : null}
          </Pressable>
        );
      })}
      <TextInput style={[styles.input, { minHeight: 80 }]} multiline value={justification} onChangeText={setJustification}
        placeholder="Business justification (min. 10 characters)" accessibilityLabel="Business justification" />
      <Button label="Submit request" disabled={busy || !selected.length || justification.trim().length < 10}
        onPress={async () => {
          setBusy(true);
          setError(null);
          try {
            await api.post('/access-requests', { roleIds: selected, justification: justification.trim() });
            onDone();
          } catch (e) {
            setError(errorMessage(e));
          } finally {
            setBusy(false);
          }
        }} />
    </Card>
  );
}
