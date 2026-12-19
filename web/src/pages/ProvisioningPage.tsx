import { Button, MenuItem, Stack, TextField, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { get, post, type Page } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';

interface Connector { id: string; name: string; type: string; baseUrl: string; enabled: boolean; credentialsConfigured: boolean; lastReconciledAt?: string; deprovisionAction: string }
interface Job { id: string; operation: string; status: string; attempts: number; lastError?: string; identityId?: string; connectorId: string; createdAt: string; nextAttemptAt: string; triggerReason?: string }

export function ProvisioningPage() {
  const qc = useQueryClient();
  const [status, setStatus] = useState('DEAD');
  const connectors = useQuery({ queryKey: ['connectors'], queryFn: () => get<Connector[]>('/provisioning/connectors') });
  const jobs = useQuery({ queryKey: ['jobs', status], queryFn: () => get<Page<Job>>('/provisioning/jobs', { status: status || undefined, size: 100 }) });
  const [result, setResult] = useState<string | null>(null);
  const act = useMutation({ mutationFn: (fn: () => Promise<unknown>) => fn(), onSuccess: () => qc.invalidateQueries() });
  const name = (id: string) => connectors.data?.find((c) => c.id === id)?.name ?? id;
  return (
    <>
      <PageHeader title="Provisioning" subtitle="Connectors to target systems, job queue and failure remediation. Configure connectors through the API (credentials are encrypted in OpenBao)." />
      <ErrorAlert error={connectors.error ?? jobs.error ?? act.error} />
      {result && <Typography sx={{ mb: 1 }}>{result}</Typography>}
      <DataTable rows={connectors.data} rowKey={(c) => c.id} empty="No connectors configured."
        columns={[
          { key: 'n', header: 'Connector', render: (c) => <><b>{c.name}</b><Typography variant="body2" color="text.secondary">{c.type} · {c.baseUrl}</Typography></> },
          { key: 'cred', header: 'Credentials', render: (c) => (c.credentialsConfigured ? 'configured' : 'missing') },
          { key: 'rec', header: 'Last reconciliation', render: (c) => fmt(c.lastReconciledAt) },
          { key: 'en', header: 'State', render: (c) => <StatusChip value={c.enabled ? 'ACTIVE' : 'DISABLED'} /> },
          {
            key: 'a', header: '', render: (c) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                <Button size="small" onClick={() => act.mutate(async () => { const r = await post<{ ok: boolean; error?: string }>(`/provisioning/connectors/${c.id}/test`); setResult(`${c.name}: ${r.ok ? 'connection OK' : r.error}`); })}>Test</Button>
                <Button size="small" onClick={() => act.mutate(() => post(`/provisioning/connectors/${c.id}/enabled?value=${!c.enabled}`))}>{c.enabled ? 'Disable' : 'Enable'}</Button>
                <Button size="small" disabled={!c.enabled} onClick={() => act.mutate(() => post(`/provisioning/connectors/${c.id}/reconcile`))}>Reconcile</Button>
              </Stack>
            ),
          },
        ]} />
      <Stack direction="row" sx={{ justifyContent: 'space-between', alignItems: 'center', mt: 3, mb: 1 }}>
        <Typography variant="h6" component="h2">Jobs</Typography>
        <TextField select size="small" label="Status" value={status} onChange={(e) => setStatus(e.target.value)} sx={{ minWidth: 180 }}>
          <MenuItem value="">All</MenuItem>
          {['PENDING', 'RUNNING', 'SUCCEEDED', 'DEAD', 'CANCELLED'].map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
        </TextField>
      </Stack>
      <DataTable rows={jobs.data?.items} rowKey={(j) => j.id} empty="No jobs in this state."
        columns={[
          { key: 'c', header: 'Connector', render: (j) => name(j.connectorId) },
          { key: 'op', header: 'Operation', render: (j) => `${j.operation}${j.triggerReason ? ` (${j.triggerReason})` : ''}` },
          { key: 'st', header: 'Status', render: (j) => <StatusChip value={j.status} /> },
          { key: 'att', header: 'Attempts', render: (j) => j.attempts },
          { key: 'err', header: 'Last error', render: (j) => j.lastError ?? '' },
          { key: 't', header: 'Created', render: (j) => fmt(j.createdAt) },
          {
            key: 'a', header: '', render: (j) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                {(j.status === 'DEAD' || j.status === 'CANCELLED') && <Button size="small" onClick={() => act.mutate(() => post(`/provisioning/jobs/${j.id}/retry`))}>Retry</Button>}
                {(j.status === 'PENDING' || j.status === 'DEAD') && <Button size="small" color="error" onClick={() => act.mutate(() => post(`/provisioning/jobs/${j.id}/cancel`))}>Cancel</Button>}
              </Stack>
            ),
          },
        ]} />
    </>
  );
}
