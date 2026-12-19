import { Button, MenuItem, Stack, TextField } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { get, patch, type Page } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { PersonName } from './ReviewsPage';

interface Alert { id: string; identityId?: string; severity: string; title: string; status: string; createdAt: string; notes: { note: string }[] }

export function RiskPage() {
  const qc = useQueryClient();
  const [status, setStatus] = useState('OPEN');
  const alerts = useQuery({ queryKey: ['alerts', status], queryFn: () => get<Page<Alert>>('/risk/alerts', { status: status || undefined, size: 100 }) });
  const [update, setUpdate] = useState<{ a: Alert; status: string } | null>(null);
  return (
    <>
      <PageHeader title="Risk & alerts" subtitle="Explainable risk signals; every automated action can be reviewed and overridden by a person."
        actions={<TextField select size="small" label="Status" value={status} onChange={(e) => setStatus(e.target.value)} sx={{ minWidth: 180 }}>
          <MenuItem value="">All</MenuItem>{['OPEN', 'ACKNOWLEDGED', 'RESOLVED', 'FALSE_POSITIVE'].map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}</TextField>} />
      <ErrorAlert error={alerts.error} />
      <DataTable rows={alerts.data?.items} rowKey={(a) => a.id} empty="No alerts."
        columns={[
          { key: 'sev', header: 'Severity', render: (a) => <StatusChip value={a.severity} /> },
          { key: 't', header: 'Alert', render: (a) => a.title },
          { key: 'who', header: 'Identity', render: (a) => (a.identityId ? <PersonName id={a.identityId} /> : '—') },
          { key: 'at', header: 'Raised', render: (a) => fmt(a.createdAt) },
          { key: 'st', header: 'Status', render: (a) => <StatusChip value={a.status} /> },
          {
            key: 'x', header: '', render: (a) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                {a.status === 'OPEN' && <Button size="small" onClick={() => setUpdate({ a, status: 'ACKNOWLEDGED' })}>Acknowledge</Button>}
                {a.status !== 'RESOLVED' && a.status !== 'FALSE_POSITIVE' && <>
                  <Button size="small" onClick={() => setUpdate({ a, status: 'RESOLVED' })}>Resolve</Button>
                  <Button size="small" onClick={() => setUpdate({ a, status: 'FALSE_POSITIVE' })}>False positive</Button></>}
              </Stack>
            ),
          },
        ]} />
      <ConfirmDialog open={!!update} title={`Mark alert ${update?.status.toLowerCase().replace('_', ' ')}`} message={update?.a.title}
        reasonLabel="Investigation notes" reasonRequired onClose={() => setUpdate(null)}
        onConfirm={async (note) => { await patch(`/risk/alerts/${update!.a.id}`, { status: update!.status, note }); await qc.invalidateQueries({ queryKey: ['alerts'] }); }} />
    </>
  );
}
