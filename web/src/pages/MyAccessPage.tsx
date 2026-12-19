import { Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, Stack, TextField, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';

export interface Assignment { id: string; roleId: string; roleName: string; validFrom: string; validUntil?: string; source: string; status: string; privileged: boolean }
interface Role { id: string; name: string; description?: string; privileged: boolean; maxAssignmentDays?: number }
interface AccessRequest { id: string; status: string; justification: string; createdAt: string; decidedAt?: string; outcomeComment?: string; items: { roleName: string; status: string }[]; sodFindings: { rule: string; severity: string }[] }

export function MyAccessPage() {
  const me = useAuth((s) => s.me);
  const qc = useQueryClient();
  const assignments = useQuery({ queryKey: ['assignments', me?.id], queryFn: () => get<Assignment[]>(`/identities/${me!.id}/assignments`), enabled: !!me });
  const requests = useQuery({ queryKey: ['my-requests', 'list'], queryFn: () => get<Page<AccessRequest>>('/access-requests/mine', { size: 50 }) });
  const [requesting, setRequesting] = useState(false);
  const [cancel, setCancel] = useState<AccessRequest | null>(null);
  const [resubmit, setResubmit] = useState<AccessRequest | null>(null);
  const refresh = () => qc.invalidateQueries({ queryKey: ['my-requests'] });

  return (
    <>
      <PageHeader title="My access" subtitle="Roles you hold and access you have requested" actions={<Button variant="contained" onClick={() => setRequesting(true)}>Request access</Button>} />
      <ErrorAlert error={assignments.error ?? requests.error} />
      <DataTable
        rows={assignments.data}
        loading={assignments.isLoading}
        rowKey={(a) => a.id}
        empty="You hold no roles yet."
        columns={[
          { key: 'role', header: 'Role', render: (a) => <>{a.roleName} {a.privileged && <StatusChip value="HIGH" />}</> },
          { key: 'source', header: 'Granted via', render: (a) => a.source.replaceAll('_', ' ').toLowerCase() },
          { key: 'from', header: 'Since', render: (a) => fmt(a.validFrom) },
          { key: 'until', header: 'Expires', render: (a) => fmt(a.validUntil) },
        ]}
      />
      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>My requests</Typography>
      <DataTable
        rows={requests.data?.items}
        loading={requests.isLoading}
        rowKey={(r) => r.id}
        empty="No access requests."
        columns={[
          { key: 'roles', header: 'Roles', render: (r) => r.items.map((i) => i.roleName).join(', ') },
          { key: 'status', header: 'Status', render: (r) => <StatusChip value={r.status} /> },
          { key: 'created', header: 'Submitted', render: (r) => fmt(r.createdAt) },
          { key: 'comment', header: 'Outcome', render: (r) => r.outcomeComment ?? (r.sodFindings.length ? `SoD: ${r.sodFindings.map((f) => f.rule).join(', ')}` : '') },
          {
            key: 'actions', header: '', render: (r) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                {r.status === 'PENDING_APPROVAL' && <Button size="small" onClick={() => setCancel(r)}>Cancel</Button>}
                {(r.status === 'REJECTED' || r.status === 'EXPIRED') && <Button size="small" onClick={() => setResubmit(r)}>Resubmit</Button>}
              </Stack>
            ),
          },
        ]}
      />
      <RequestDialog open={requesting} onClose={() => setRequesting(false)} onDone={refresh} />
      <ConfirmDialog open={!!cancel} title="Cancel access request" reasonLabel="Reason" reasonRequired onClose={() => setCancel(null)}
        onConfirm={async (reason) => { await post(`/access-requests/${cancel!.id}/cancel`, { reason }); await refresh(); }} />
      <ConfirmDialog open={!!resubmit} title="Resubmit access request" reasonLabel="Updated justification (min. 10 characters)" reasonRequired
        onClose={() => setResubmit(null)} onConfirm={async (reason) => { await post(`/access-requests/${resubmit!.id}/resubmit`, { reason }); await refresh(); }} />
    </>
  );
}

function RequestDialog({ open, onClose, onDone }: { open: boolean; onClose: () => void; onDone: () => void }) {
  const catalog = useQuery({ queryKey: ['requestable'], queryFn: () => get<Role[]>('/roles/requestable'), enabled: open });
  const [selected, setSelected] = useState<string[]>([]);
  const [justification, setJustification] = useState('');
  const [days, setDays] = useState('');
  const submit = useMutation({
    mutationFn: () => post('/access-requests', { roleIds: selected, justification, durationDays: days ? Number(days) : undefined }),
    onSuccess: () => { onDone(); close(); },
  });
  const close = () => { setSelected([]); setJustification(''); setDays(''); submit.reset(); onClose(); };
  return (
    <Dialog open={open} onClose={close} fullWidth maxWidth="sm">
      <DialogTitle>Request access</DialogTitle>
      <DialogContent>
        <ErrorAlert error={submit.error ?? catalog.error} />
        <Typography variant="subtitle2" sx={{ mt: 1 }}>Requestable roles</Typography>
        {catalog.data?.length === 0 && <Typography color="text.secondary">No roles are currently requestable.</Typography>}
        <Stack>
          {catalog.data?.map((r) => (
            <FormControlLabel
              key={r.id}
              control={<Checkbox checked={selected.includes(r.id)} onChange={(e) => setSelected((s) => e.target.checked ? [...s, r.id] : s.filter((x) => x !== r.id))} />}
              label={`${r.name}${r.privileged ? ' (privileged – extra approval)' : ''}${r.description ? ` — ${r.description}` : ''}`}
            />
          ))}
        </Stack>
        <TextField fullWidth multiline minRows={3} sx={{ mt: 2 }} label="Business justification" value={justification}
          onChange={(e) => setJustification(e.target.value)} helperText="At least 10 characters; visible to approvers" />
        <TextField fullWidth sx={{ mt: 2 }} type="number" label="Needed for (days, optional)" value={days} onChange={(e) => setDays(e.target.value)} />
      </DialogContent>
      <DialogActions>
        <Button onClick={close}>Cancel</Button>
        <Button variant="contained" disabled={!selected.length || justification.trim().length < 10 || submit.isPending} onClick={() => submit.mutate()}>Submit request</Button>
      </DialogActions>
    </Dialog>
  );
}
