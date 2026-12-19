import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Text, View } from 'react-native';
import { api, errorMessage, type Page } from '../../src/api';
import { confirmPresence } from '../../src/auth/biometrics';
import { Button, Card, CommentModal, ErrorText, fmt, Loading, Muted, Screen, styles } from '../../src/ui';

export interface Task {
  id: string;
  title: string;
  subjectType: string;
  stage: string;
  dueAt: string;
  originalAssigneeId?: string;
}

/** Approver inbox: approvals require a local biometric/passcode confirmation before they are sent. */
export default function Approvals() {
  const qc = useQueryClient();
  const tasks = useQuery({ queryKey: ['tasks'], queryFn: () => api.get<Page<Task>>('/approvals/tasks?status=PENDING&size=50') });
  const [decision, setDecision] = useState<{ task: Task; approve: boolean } | null>(null);

  const decide = async (comment: string) => {
    if (!decision) return;
    if (decision.approve && !(await confirmPresence('Confirm approval'))) {
      throw new Error('Approval was not confirmed');
    }
    try {
      await api.post(`/approvals/tasks/${decision.task.id}/decision`, { approve: decision.approve, comment });
    } catch (e) {
      throw new Error(errorMessage(e), { cause: e });
    }
    setDecision(null);
    await qc.invalidateQueries({ queryKey: ['tasks'] });
  };

  return (
    <Screen refreshing={tasks.isFetching} onRefresh={() => void tasks.refetch()}>
      <ErrorText error={tasks.error ? errorMessage(tasks.error) : null} />
      {tasks.isLoading && <Loading />}
      {tasks.data?.items.length === 0 && <Muted>Nothing waiting for your approval.</Muted>}
      {tasks.data?.items.map((t) => (
        <Card key={t.id}>
          <Text style={{ fontWeight: '600', fontSize: 16 }}>{t.title}</Text>
          <Muted>{t.stage}{t.originalAssigneeId ? ' · delegated or escalated to you' : ''}</Muted>
          <Text style={{ color: new Date(t.dueAt) < new Date() ? '#c62828' : undefined }}>Due {fmt(t.dueAt)}</Text>
          <View style={styles.row}>
            <Button label="Reject" kind="danger" onPress={() => setDecision({ task: t, approve: false })} />
            <Button label="Approve" onPress={() => setDecision({ task: t, approve: true })} />
          </View>
        </Card>
      ))}
      <CommentModal visible={!!decision} title={decision?.approve ? 'Approve request' : 'Reject request'}
        required={!decision?.approve} danger={!decision?.approve} confirmLabel={decision?.approve ? 'Approve' : 'Reject'}
        onCancel={() => setDecision(null)} onConfirm={decide} />
    </Screen>
  );
}
