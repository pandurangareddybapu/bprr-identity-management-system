import { Button, MenuItem, Stack, TextField } from '@mui/material';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { download, get } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ErrorAlert, PageHeader } from '../components/common';

export function ReportsPage() {
  const reports = useQuery({ queryKey: ['reports'], queryFn: () => get<string[]>('/reports') });
  const [name, setName] = useState('identities');
  const [days, setDays] = useState(30);
  const data = useQuery({ queryKey: ['report', name, days], queryFn: () => get<Record<string, unknown>[]>(`/reports/${name}`, { days }) });
  const exp = useMutation({ mutationFn: () => download(`/reports/${name}/export`, `report-${name}.csv`, { days }) });
  const cols = Object.keys(data.data?.[0] ?? {});
  return (
    <>
      <PageHeader title="Reports" subtitle="Tenant-scoped operational and compliance reports"
        actions={<Button onClick={() => exp.mutate()} disabled={!data.data?.length}>Export CSV</Button>} />
      <Stack direction="row" sx={{ gap: 2, mb: 2 }}>
        <TextField select size="small" label="Report" value={name} onChange={(e) => setName(e.target.value)} sx={{ minWidth: 240 }}>
          {[...(reports.data ?? [])].sort().map((r) => <MenuItem key={r} value={r}>{r.replaceAll('-', ' ')}</MenuItem>)}
        </TextField>
        <TextField select size="small" label="Period" value={days} onChange={(e) => setDays(Number(e.target.value))}>
          {[7, 30, 90, 365].map((d) => <MenuItem key={d} value={d}>Last {d} days</MenuItem>)}
        </TextField>
      </Stack>
      <ErrorAlert error={data.error ?? exp.error} />
      <DataTable rows={data.data} loading={data.isLoading} rowKey={(r) => JSON.stringify(r)} empty="No data for this period."
        columns={cols.map((c) => ({ key: c, header: c.replaceAll('_', ' '), render: (r: Record<string, unknown>) => String(r[c] ?? '') }))} />
    </>
  );
}
