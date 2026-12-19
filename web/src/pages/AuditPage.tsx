import { Alert, Button, Stack, TextField } from '@mui/material';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { download, get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';

interface Event { id: string; sequenceNo: number; occurredAt: string; actorId: string; actorType: string; subjectId?: string; action: string; resourceType: string; resourceId?: string; outcome: string; reason?: string; correlationId: string; clientIp?: string; details: Record<string, unknown> }
interface Verification { valid: boolean; eventsChecked: number; message: string }

export function AuditPage() {
  const can = useAuth((s) => s.can);
  const [filters, setFilters] = useState({ action: '', subjectId: '', correlationId: '' });
  const [applied, setApplied] = useState(filters);
  const [page, setPage] = useState(0);
  const events = useQuery({
    queryKey: ['audit', applied, page],
    queryFn: () => get<Page<Event>>('/audit/events', { action: applied.action || undefined, subjectId: applied.subjectId || undefined, correlationId: applied.correlationId || undefined, page, size: 50 }),
  });
  const verify = useMutation({ mutationFn: () => post<Verification>('/audit/verify') });
  const exportCsv = useMutation({ mutationFn: () => download('/audit/events/export', 'audit-export.csv', { action: applied.action || undefined, subjectId: applied.subjectId || undefined }) });
  return (
    <>
      <PageHeader title="Audit log" subtitle="Append-only, hash-chained record of security-relevant actions"
        actions={<>
          <Button onClick={() => verify.mutate()} disabled={verify.isPending}>Verify integrity</Button>
          {can('audit:export') && <Button onClick={() => exportCsv.mutate()} disabled={exportCsv.isPending}>Export CSV</Button>}
        </>} />
      <ErrorAlert error={events.error ?? verify.error ?? exportCsv.error} />
      {verify.data && <Alert severity={verify.data.valid ? 'success' : 'error'} sx={{ mb: 2 }}>{verify.data.message} ({verify.data.eventsChecked} events checked)</Alert>}
      <Stack direction={{ xs: 'column', md: 'row' }} component="form" onSubmit={(e) => { e.preventDefault(); setApplied(filters); setPage(0); }} sx={{ gap: 2, mb: 2 }}>
        <TextField size="small" label="Action (e.g. identity.created)" value={filters.action} onChange={(e) => setFilters({ ...filters, action: e.target.value })} />
        <TextField size="small" label="Subject identity id" value={filters.subjectId} onChange={(e) => setFilters({ ...filters, subjectId: e.target.value })} />
        <TextField size="small" label="Correlation id" value={filters.correlationId} onChange={(e) => setFilters({ ...filters, correlationId: e.target.value })} />
        <Button type="submit" variant="outlined">Filter</Button>
      </Stack>
      <DataTable rows={events.data?.items} loading={events.isLoading} rowKey={(e) => e.id}
        page={events.data ? { page, size: 50, total: events.data.totalItems, onChange: setPage } : undefined}
        columns={[
          { key: 'seq', header: '#', render: (e) => e.sequenceNo },
          { key: 'at', header: 'When', render: (e) => fmt(e.occurredAt) },
          { key: 'action', header: 'Action', render: (e) => <code>{e.action}</code> },
          { key: 'res', header: 'Resource', render: (e) => `${e.resourceType}${e.resourceId ? ` ${e.resourceId.slice(0, 8)}…` : ''}` },
          { key: 'actor', header: 'Actor', render: (e) => `${e.actorType} ${e.actorId.slice(0, 8)}…` },
          { key: 'out', header: 'Outcome', render: (e) => <StatusChip value={e.outcome === 'SUCCESS' ? 'SUCCEEDED' : e.outcome === 'DENIED' ? 'REJECTED' : 'FAILED'} /> },
          { key: 'det', header: 'Details', render: (e) => <code style={{ fontSize: 12 }}>{e.reason ? `${e.reason} ` : ''}{JSON.stringify(e.details).slice(0, 160)}</code> },
        ]} />
    </>
  );
}
