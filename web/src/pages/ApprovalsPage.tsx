import { Button, Stack, Typography } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { del, get, post, type Page } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Task { id: string; processId: string; title: string; subjectType: string; stage: string; status: string; dueAt: string; createdAt: string; originalAssigneeId?: string }
interface Delegation { id: string; delegateId: string; validFrom: string; validUntil: string; reason?: string; revoked: boolean }

const delegationSchema = z.object({
  delegateId: z.uuid('Enter the delegate identity id'),
  validUntil: z.string().min(1, 'Required'),
  reason: z.string().max(500).optional(),
});

export function ApprovalsPage() {
  const qc = useQueryClient();
  const [page, setPage] = useState(0);
  const tasks = useQuery({ queryKey: ['tasks', 'PENDING', page], queryFn: () => get<Page<Task>>('/approvals/tasks', { status: 'PENDING', page, size: 25 }) });
  const delegations = useQuery({ queryKey: ['delegations'], queryFn: () => get<Delegation[]>('/me/delegations') });
  const [decision, setDecision] = useState<{ task: Task; approve: boolean } | null>(null);
  const [delegating, setDelegating] = useState(false);
  const refresh = () => qc.invalidateQueries({ queryKey: ['tasks'] });

  return (
    <>
      <PageHeader title="Approvals" subtitle="Requests waiting for your decision" actions={<Button onClick={() => setDelegating(true)}>Delegate while away</Button>} />
      <ErrorAlert error={tasks.error} />
      <DataTable
        rows={tasks.data?.items}
        loading={tasks.isLoading}
        rowKey={(t) => t.id}
        empty="Nothing to approve. 🎉"
        page={tasks.data ? { page, size: 25, total: tasks.data.totalItems, onChange: setPage } : undefined}
        columns={[
          { key: 'title', header: 'Request', render: (t) => <><Typography sx={{ fontWeight: 600 }}>{t.title}</Typography><Typography variant="body2" color="text.secondary">{t.stage}{t.originalAssigneeId ? ' · delegated/escalated to you' : ''}</Typography></> },
          { key: 'type', header: 'Type', render: (t) => t.subjectType.replaceAll('_', ' ').toLowerCase() },
          { key: 'due', header: 'Due', render: (t) => <span style={{ color: new Date(t.dueAt) < new Date() ? '#c62828' : undefined }}>{fmt(t.dueAt)}</span> },
          {
            key: 'actions', header: 'Decision', render: (t) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                <Button size="small" variant="contained" color="success" onClick={() => setDecision({ task: t, approve: true })}>Approve</Button>
                <Button size="small" variant="outlined" color="error" onClick={() => setDecision({ task: t, approve: false })}>Reject</Button>
              </Stack>
            ),
          },
        ]}
      />
      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>My delegations</Typography>
      <DataTable
        rows={delegations.data}
        rowKey={(d) => d.id}
        empty="No delegations."
        columns={[
          { key: 'delegate', header: 'Delegate', render: (d) => d.delegateId },
          { key: 'from', header: 'From', render: (d) => fmt(d.validFrom) },
          { key: 'until', header: 'Until', render: (d) => fmt(d.validUntil) },
          { key: 'state', header: 'State', render: (d) => <StatusChip value={d.revoked ? 'CANCELLED' : 'ACTIVE'} /> },
          { key: 'a', header: '', render: (d) => !d.revoked && <Button size="small" onClick={async () => { await del(`/me/delegations/${d.id}`); await qc.invalidateQueries({ queryKey: ['delegations'] }); }}>Revoke</Button> },
        ]}
      />
      <ConfirmDialog
        open={!!decision}
        title={decision?.approve ? 'Approve request' : 'Reject request'}
        message={decision?.task.title}
        reasonLabel={decision?.approve ? 'Comment (optional)' : 'Reason for rejection'}
        reasonRequired={!decision?.approve}
        confirmLabel={decision?.approve ? 'Approve' : 'Reject'}
        danger={!decision?.approve}
        onClose={() => setDecision(null)}
        onConfirm={async (comment) => { await post(`/approvals/tasks/${decision!.task.id}/decision`, { approve: decision!.approve, comment }); await refresh(); }}
      />
      <FormDialog
        open={delegating}
        title="Delegate approvals"
        schema={delegationSchema}
        defaults={{ delegateId: '', validUntil: '', reason: '' }}
        fields={[
          { name: 'delegateId', label: 'Delegate identity id' },
          { name: 'validUntil', label: 'Until', type: 'datetime' },
          { name: 'reason', label: 'Reason' },
        ]}
        onClose={() => setDelegating(false)}
        onSubmit={async (v) => {
          await post('/me/delegations', { ...v, validUntil: new Date(v.validUntil).toISOString() });
          await qc.invalidateQueries({ queryKey: ['delegations'] });
        }}
      />
    </>
  );
}
