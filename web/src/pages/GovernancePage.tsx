import { Button, Stack, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { download, get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Campaign { id: string; name: string; scope: string; reviewerStrategy: string; dueAt: string; status: string; progress: Record<string, number>; autoRevoke: boolean }
interface Finding { id: string; type: string; severity: string; summary: string; status: string; createdAt: string; lastSeenAt: string }

export function GovernancePage() {
  const qc = useQueryClient();
  const { can, me } = useAuth();
  const campaigns = useQuery({ queryKey: ['campaigns'], queryFn: () => get<Campaign[]>('/governance/reviews') });
  const findings = useQuery({ queryKey: ['findings'], queryFn: () => get<Page<Finding>>('/governance/findings', { status: 'OPEN', size: 100 }), enabled: can('governance:read') });
  const [creating, setCreating] = useState(false);
  const [resolve, setResolve] = useState<{ f: Finding; status: string } | null>(null);
  const act = useMutation({ mutationFn: (fn: () => Promise<unknown>) => fn(), onSuccess: () => qc.invalidateQueries() });
  const manage = can('review:manage');
  return (
    <>
      <PageHeader title="Governance" subtitle="Access certification campaigns and detective controls"
        actions={manage && <><Button variant="contained" onClick={() => setCreating(true)}>New campaign</Button><Button onClick={() => act.mutate(() => post('/governance/findings/scan'))}>Run scan now</Button></>} />
      <ErrorAlert error={campaigns.error ?? act.error} />
      <DataTable rows={campaigns.data} loading={campaigns.isLoading} rowKey={(c) => c.id} empty="No campaigns yet."
        columns={[
          { key: 'name', header: 'Campaign', render: (c) => <><b>{c.name}</b><Typography variant="body2" color="text.secondary">{c.scope} · reviewers: {c.reviewerStrategy}</Typography></> },
          { key: 'due', header: 'Due', render: (c) => fmt(c.dueAt) },
          { key: 'prog', header: 'Progress', render: (c) => `${c.progress.CERTIFY ?? 0} kept · ${(c.progress.REVOKE ?? 0) + (c.progress.NOT_REVIEWED_REVOKED ?? 0)} removed · ${c.progress.PENDING ?? 0} pending` },
          { key: 'st', header: 'Status', render: (c) => <StatusChip value={c.status} /> },
          {
            key: 'a', header: '', render: (c) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                {manage && c.status === 'DRAFT' && <Button size="small" onClick={() => act.mutate(() => post(`/governance/reviews/${c.id}/launch`))}>Launch</Button>}
                {manage && c.status === 'ACTIVE' && <Button size="small" onClick={() => act.mutate(() => post(`/governance/reviews/${c.id}/complete`))}>Close</Button>}
                {c.status !== 'DRAFT' && <Button size="small" onClick={() => act.mutate(() => download(`/governance/reviews/${c.id}/evidence`, `evidence-${c.name}.csv`))}>Evidence</Button>}
              </Stack>
            ),
          },
        ]} />
      {can('governance:read') && (
        <>
          <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>Open findings</Typography>
          <DataTable rows={findings.data?.items} rowKey={(f) => f.id} empty="No open findings."
            columns={[
              { key: 'type', header: 'Type', render: (f) => f.type.replaceAll('_', ' ').toLowerCase() },
              { key: 'sev', header: 'Severity', render: (f) => <StatusChip value={f.severity} /> },
              { key: 'sum', header: 'Finding', render: (f) => f.summary },
              { key: 'seen', header: 'Last seen', render: (f) => fmt(f.lastSeenAt) },
              { key: 'a', header: '', render: (f) => manage && <Stack direction="row" sx={{ gap: 1 }}>
                <Button size="small" onClick={() => setResolve({ f, status: 'RESOLVED' })}>Resolve</Button>
                <Button size="small" onClick={() => setResolve({ f, status: 'RISK_ACCEPTED' })}>Accept risk</Button></Stack> },
            ]} />
        </>
      )}
      <FormDialog open={creating} title="New access review campaign"
        schema={z.object({ name: z.string().min(3), scope: z.enum(['ALL', 'APPLICATION', 'ROLE', 'PRIVILEGED']), scopeRef: z.string().optional(),
          reviewerStrategy: z.enum(['MANAGER', 'ROLE_OWNER', 'APPLICATION_OWNER', 'SPECIFIC']), specificReviewerId: z.string().optional(),
          fallbackReviewerId: z.uuid(), dueAt: z.string().min(1), autoRevoke: z.boolean(), recurrenceMonths: z.coerce.number().int().min(0).max(24) })}
        defaults={{ name: '', scope: 'PRIVILEGED', scopeRef: '', reviewerStrategy: 'MANAGER', specificReviewerId: '', fallbackReviewerId: me?.id ?? '', dueAt: '', autoRevoke: true, recurrenceMonths: 3 }}
        fields={[
          { name: 'name', label: 'Name' },
          { name: 'scope', label: 'Scope', type: 'select', options: ['ALL', 'APPLICATION', 'ROLE', 'PRIVILEGED'].map((v) => ({ value: v, label: v })) },
          { name: 'scopeRef', label: 'Application or role id (for APPLICATION/ROLE scope)' },
          { name: 'reviewerStrategy', label: 'Reviewer', type: 'select', options: ['MANAGER', 'ROLE_OWNER', 'APPLICATION_OWNER', 'SPECIFIC'].map((v) => ({ value: v, label: v })) },
          { name: 'specificReviewerId', label: 'Specific reviewer id (SPECIFIC only)' },
          { name: 'fallbackReviewerId', label: 'Fallback reviewer id' },
          { name: 'dueAt', label: 'Due', type: 'datetime' },
          { name: 'recurrenceMonths', label: 'Repeat every N months (0 = once)', type: 'number' },
          { name: 'autoRevoke', label: 'Remove access that is not reviewed by the due date', type: 'checkbox' },
        ]}
        onClose={() => setCreating(false)}
        onSubmit={async (v) => {
          await post('/governance/reviews', { ...v, scopeRef: v.scopeRef || undefined, specificReviewerId: v.specificReviewerId || undefined,
            dueAt: new Date(v.dueAt).toISOString(), recurrenceMonths: v.recurrenceMonths || undefined });
          await qc.invalidateQueries({ queryKey: ['campaigns'] });
        }} />
      <ConfirmDialog open={!!resolve} title={resolve?.status === 'RESOLVED' ? 'Resolve finding' : 'Accept risk'} message={resolve?.f.summary}
        reasonLabel="Resolution notes" reasonRequired onClose={() => setResolve(null)}
        onConfirm={async (resolution) => { await post(`/governance/findings/${resolve!.f.id}/resolve`, { status: resolve!.status, resolution }); await qc.invalidateQueries({ queryKey: ['findings'] }); }} />
    </>
  );
}
