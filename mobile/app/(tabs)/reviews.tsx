import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Text, View } from 'react-native';
import { api, errorMessage, type Page } from '../../src/api';
import { Badge, Button, Card, CommentModal, ErrorText, Loading, Muted, Screen, styles } from '../../src/ui';

interface Item { id: string; identityId: string; roleName: string; privileged: boolean }
interface Identity { displayName: string; username: string }

function Person({ id }: { id: string }) {
  const q = useQuery({ queryKey: ['identity', id], queryFn: () => api.get<Identity>(`/identities/${id}`), retry: false, staleTime: 300_000 });
  return <Text style={{ fontWeight: '600' }}>{q.data ? `${q.data.displayName} (${q.data.username})` : id}</Text>;
}

export default function Reviews() {
  const qc = useQueryClient();
  const items = useQuery({ queryKey: ['review-items'], queryFn: () => api.get<Page<Item>>('/governance/my-review-items?size=100') });
  const [revoke, setRevoke] = useState<Item | null>(null);
  const [error, setError] = useState<string | null>(null);
  const decide = async (item: Item, decision: 'CERTIFY' | 'REVOKE', comment?: string) => {
    setError(null);
    try {
      await api.post(`/governance/review-items/${item.id}/decision`, { decision, comment });
      await qc.invalidateQueries({ queryKey: ['review-items'] });
    } catch (e) {
      const msg = errorMessage(e);
      setError(msg);
      throw new Error(msg, { cause: e });
    }
  };
  return (
    <Screen refreshing={items.isFetching} onRefresh={() => void items.refetch()}>
      <Muted>Confirm that each person still needs their access. Unreviewed access may be removed automatically.</Muted>
      <ErrorText error={error ?? (items.error ? errorMessage(items.error) : null)} />
      {items.isLoading && <Loading />}
      {items.data?.items.length === 0 && <Muted>No access to review right now.</Muted>}
      {items.data?.items.map((i) => (
        <Card key={i.id}>
          <Person id={i.identityId} />
          <Text>{i.roleName}</Text>
          {i.privileged && <Badge value="HIGH" />}
          <View style={styles.row}>
            <Button label="Remove" kind="danger" onPress={() => setRevoke(i)} />
            <Button label="Keep" onPress={() => void decide(i, 'CERTIFY').catch(() => undefined)} />
          </View>
        </Card>
      ))}
      <CommentModal visible={!!revoke} title="Remove access" required danger confirmLabel="Remove"
        onCancel={() => setRevoke(null)}
        onConfirm={async (comment) => { await decide(revoke!, 'REVOKE', comment); setRevoke(null); }} />
    </Screen>
  );
}
