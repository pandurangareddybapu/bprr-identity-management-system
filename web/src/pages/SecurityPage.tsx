import { Button, Stack, TextField, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { del, get, post, type Page } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Session { id: string; ipAddress: string; started: string; lastAccess: string; clients: string[] }
interface Device { id: string; name: string; platform: string; lastSeenAt: string; lastIp?: string; trusted: boolean; revokedAt?: string }
interface SshKey { id: string; fingerprint: string; keyType: string; keyBits: number; comment?: string; expiresAt: string; status: string }
interface Elevation { id: string; roleId: string; status: string; emergency: boolean; durationMinutes: number; expiresAt?: string; createdAt: string; justification: string }
interface Role { id: string; name: string; privileged: boolean }

const elevationSchema = z.object({
  roleId: z.string().min(1, 'Choose a role'),
  durationMinutes: z.coerce.number().int().min(15).max(1440),
  justification: z.string().min(10, 'At least 10 characters'),
  ticketRef: z.string().max(100).optional(),
  emergency: z.boolean(),
});

export function SecurityPage() {
  const qc = useQueryClient();
  const sessions = useQuery({ queryKey: ['sessions'], queryFn: () => get<Session[]>('/me/sessions') });
  const devices = useQuery({ queryKey: ['devices'], queryFn: () => get<Device[]>('/me/devices') });
  const keys = useQuery({ queryKey: ['ssh-keys'], queryFn: () => get<SshKey[]>('/me/ssh-keys') });
  const elevations = useQuery({ queryKey: ['elevations'], queryFn: () => get<Page<Elevation>>('/privileged/requests/mine') });
  const roles = useQuery({ queryKey: ['requestable'], queryFn: () => get<Role[]>('/roles/requestable') });
  const [newKey, setNewKey] = useState('');
  const [logoutAll, setLogoutAll] = useState(false);
  const [elevating, setElevating] = useState(false);
  const addKey = useMutation({
    mutationFn: () => post('/me/ssh-keys', { publicKey: newKey.trim() }),
    onSuccess: () => { setNewKey(''); void qc.invalidateQueries({ queryKey: ['ssh-keys'] }); },
  });
  const action = useMutation({ mutationFn: (fn: () => Promise<unknown>) => fn(), onSuccess: () => qc.invalidateQueries() });

  return (
    <>
      <PageHeader title="Sessions, devices & keys" actions={<Button color="error" onClick={() => setLogoutAll(true)}>Sign out everywhere</Button>} />
      <ErrorAlert error={sessions.error ?? action.error ?? addKey.error} />
      <Typography variant="h6" component="h2" sx={{ mb: 1 }}>Active sessions</Typography>
      <DataTable rows={sessions.data} rowKey={(s) => s.id} loading={sessions.isLoading} empty="No active sessions."
        columns={[
          { key: 'ip', header: 'IP address', render: (s) => s.ipAddress },
          { key: 'apps', header: 'Applications', render: (s) => s.clients.join(', ') },
          { key: 'start', header: 'Started', render: (s) => fmt(s.started) },
          { key: 'last', header: 'Last activity', render: (s) => fmt(s.lastAccess) },
          { key: 'a', header: '', render: (s) => <Button size="small" onClick={() => action.mutate(() => del(`/me/sessions/${s.id}`))}>End</Button> },
        ]} />

      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>Devices</Typography>
      <DataTable rows={devices.data} rowKey={(d) => d.id} empty="No registered devices. Devices register when you use the BPRR mobile app."
        columns={[
          { key: 'name', header: 'Device', render: (d) => `${d.name} (${d.platform})` },
          { key: 'seen', header: 'Last seen', render: (d) => `${fmt(d.lastSeenAt)} ${d.lastIp ?? ''}` },
          { key: 'state', header: 'State', render: (d) => <StatusChip value={d.revokedAt ? 'CANCELLED' : d.trusted ? 'ACTIVE' : 'PENDING'} /> },
          {
            key: 'a', header: '', render: (d) => !d.revokedAt && (
              <Stack direction="row" sx={{ gap: 1 }}>
                {!d.trusted && <Button size="small" onClick={() => action.mutate(() => post(`/me/devices/${d.id}/trust`))}>Trust</Button>}
                <Button size="small" color="error" onClick={() => action.mutate(() => del(`/me/devices/${d.id}`))}>Revoke</Button>
              </Stack>
            ),
          },
        ]} />

      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>SSH public keys</Typography>
      <Stack direction={{ xs: 'column', md: 'row' }} sx={{ gap: 1, mb: 1 }}>
        <TextField fullWidth size="small" label="Paste an OpenSSH public key (ed25519, ECDSA or RSA ≥ 3072)" value={newKey} onChange={(e) => setNewKey(e.target.value)} />
        <Button variant="contained" disabled={!newKey.trim() || addKey.isPending} onClick={() => addKey.mutate()}>Add key</Button>
      </Stack>
      <DataTable rows={keys.data} rowKey={(k) => k.id} empty="No SSH keys registered."
        columns={[
          { key: 'fp', header: 'Fingerprint', render: (k) => <code>{k.fingerprint}</code> },
          { key: 'type', header: 'Type', render: (k) => `${k.keyType} (${k.keyBits})` },
          { key: 'exp', header: 'Expires', render: (k) => fmt(k.expiresAt) },
          { key: 'status', header: 'Status', render: (k) => <StatusChip value={k.status} /> },
          { key: 'a', header: '', render: (k) => k.status === 'ACTIVE' && <Button size="small" color="error" onClick={() => action.mutate(() => del(`/me/ssh-keys/${k.id}`))}>Revoke</Button> },
        ]} />

      <Stack direction="row" sx={{ justifyContent: 'space-between', mt: 3, mb: 1 }}>
        <Typography variant="h6" component="h2">Privileged elevation</Typography>
        <Button onClick={() => setElevating(true)}>Request elevation</Button>
      </Stack>
      <DataTable rows={elevations.data?.items} rowKey={(e) => e.id} empty="No elevation requests."
        columns={[
          { key: 'j', header: 'Justification', render: (e) => e.justification },
          { key: 'd', header: 'Duration', render: (e) => `${e.durationMinutes} min${e.emergency ? ' (break-glass)' : ''}` },
          { key: 's', header: 'Status', render: (e) => <StatusChip value={e.status} /> },
          { key: 'x', header: 'Expires', render: (e) => fmt(e.expiresAt) },
          { key: 'a', header: '', render: (e) => e.status === 'ACTIVE' ? <Button size="small" onClick={() => action.mutate(() => post(`/privileged/requests/${e.id}/revoke`, { reason: 'finished early' }))}>End now</Button>
            : e.status === 'PENDING_APPROVAL' ? <Button size="small" onClick={() => action.mutate(() => post(`/privileged/requests/${e.id}/cancel`))}>Cancel</Button> : null },
        ]} />

      <ConfirmDialog open={logoutAll} danger title="Sign out everywhere" message="All your sessions, including this one, will end." confirmLabel="Sign out everywhere"
        onClose={() => setLogoutAll(false)} onConfirm={async () => { await post('/me/sessions/logout-all'); window.location.assign('/'); }} />
      <FormDialog
        open={elevating}
        title="Request privileged elevation"
        schema={elevationSchema}
        defaults={{ roleId: '', durationMinutes: 60, justification: '', ticketRef: '', emergency: false }}
        fields={[
          { name: 'roleId', label: 'Privileged role', type: 'select', options: (roles.data ?? []).filter((r) => r.privileged).map((r) => ({ value: r.id, label: r.name })) },
          { name: 'durationMinutes', label: 'Duration (minutes)', type: 'number' },
          { name: 'justification', label: 'Justification', type: 'textarea' },
          { name: 'ticketRef', label: 'Change / incident ticket' },
          { name: 'emergency', label: 'Emergency break-glass (activates immediately, max 60 min, reviewed afterwards)', type: 'checkbox' },
        ]}
        onClose={() => setElevating(false)}
        onSubmit={async (v) => { await post('/privileged/requests', v); await qc.invalidateQueries({ queryKey: ['elevations'] }); }}
      />
    </>
  );
}
