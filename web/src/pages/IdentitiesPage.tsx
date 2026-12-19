import { Button, Card, CardContent, Grid, MenuItem, Stack, TextField, Typography } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { z } from 'zod';
import { del, get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';
import type { Assignment } from './MyAccessPage';

export interface Identity { id: string; username: string; displayName: string; email?: string; phone?: string; type: string; status: string; privileged: boolean; mfaEnrolled: boolean; accountLinked: boolean; lastAuthenticatedAt?: string; createdAt: string; verificationState: string; givenName?: string; familyName?: string }
interface History { from?: string; to: string; reason?: string; changedBy: string; changedAt: string }
interface Role { id: string; name: string }
interface Session { id: string; ipAddress: string; lastAccess: string; clients: string[] }

const TYPES = ['EMPLOYEE', 'CONTRACTOR', 'VENDOR', 'GUEST', 'CUSTOMER', 'PARTNER', 'ADMINISTRATOR'];
const STATUSES = ['PENDING', 'INVITED', 'ACTIVE', 'SUSPENDED', 'LOCKED', 'DISABLED', 'TERMINATED'];

const createSchema = z.object({
  type: z.enum(TYPES as [string, ...string[]]),
  username: z.string().min(2).max(255).regex(/^[A-Za-z0-9][A-Za-z0-9._@+-]+$/, 'Letters, digits and . _ @ + - only'),
  givenName: z.string().max(100).optional(),
  familyName: z.string().max(100).optional(),
  email: z.email().or(z.literal('')).optional(),
  initialStatus: z.enum(['PENDING', 'ACTIVE']),
  sendInvitation: z.boolean(),
});

export function IdentitiesPage() {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const can = useAuth((s) => s.can);
  const [q, setQ] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [creating, setCreating] = useState(false);
  const list = useQuery({
    queryKey: ['identities', q, status, page],
    queryFn: () => get<Page<Identity>>('/identities', { q: q || undefined, status: status || undefined, page, size: 25 }),
  });
  return (
    <>
      <PageHeader title="Identities" subtitle="Employees, contractors, customers, partners and service accounts"
        actions={can('identity:manage') && <Button variant="contained" onClick={() => setCreating(true)}>New identity</Button>} />
      <Stack direction={{ xs: 'column', sm: 'row' }} sx={{ gap: 2, mb: 2 }}>
        <TextField size="small" label="Search name, username or email" value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} sx={{ minWidth: 300 }} />
        <TextField size="small" select label="Status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} sx={{ minWidth: 180 }}>
          <MenuItem value="">Any (except merged)</MenuItem>
          {STATUSES.map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
        </TextField>
      </Stack>
      <ErrorAlert error={list.error} />
      <DataTable
        rows={list.data?.items}
        loading={list.isLoading}
        rowKey={(i) => i.id}
        onRowClick={(i) => navigate(`/identities/${i.id}`)}
        page={list.data ? { page, size: 25, total: list.data.totalItems, onChange: setPage } : undefined}
        columns={[
          { key: 'name', header: 'Name', render: (i) => <><b>{i.displayName}</b><br /><Typography variant="body2" color="text.secondary">{i.username}</Typography></> },
          { key: 'type', header: 'Type', render: (i) => i.type },
          { key: 'status', header: 'Status', render: (i) => <StatusChip value={i.status} /> },
          { key: 'mfa', header: 'MFA', render: (i) => (i.mfaEnrolled ? 'Yes' : 'No') },
          { key: 'priv', header: 'Privileged', render: (i) => (i.privileged ? <StatusChip value="HIGH" /> : '') },
          { key: 'last', header: 'Last sign-in', render: (i) => fmt(i.lastAuthenticatedAt) },
        ]}
      />
      <FormDialog
        open={creating}
        title="New identity"
        schema={createSchema}
        defaults={{ type: 'EMPLOYEE', username: '', givenName: '', familyName: '', email: '', initialStatus: 'PENDING', sendInvitation: true }}
        fields={[
          { name: 'type', label: 'Type', type: 'select', options: TYPES.map((t) => ({ value: t, label: t })) },
          { name: 'username', label: 'Username' },
          { name: 'givenName', label: 'Given name' },
          { name: 'familyName', label: 'Family name' },
          { name: 'email', label: 'Email', type: 'email' },
          { name: 'initialStatus', label: 'Initial status', type: 'select', options: [{ value: 'PENDING', label: 'Pending' }, { value: 'ACTIVE', label: 'Active' }] },
          { name: 'sendInvitation', label: 'Mark as invited (send invitation from the detail page)', type: 'checkbox' },
        ]}
        onClose={() => setCreating(false)}
        onSubmit={async (v) => {
          const created = await post<Identity>('/identities', { ...v, email: v.email || undefined });
          await qc.invalidateQueries({ queryKey: ['identities'] });
          navigate(`/identities/${created.id}`);
        }}
      />
    </>
  );
}

const ACTIONS: Record<string, string[]> = {
  PENDING: ['ACTIVATE', 'TERMINATE'], INVITED: ['ACTIVATE', 'SUSPEND', 'DISABLE', 'TERMINATE'],
  ACTIVE: ['SUSPEND', 'LOCK', 'DISABLE', 'TERMINATE'], SUSPENDED: ['ENABLE', 'DISABLE', 'TERMINATE'],
  LOCKED: ['UNLOCK', 'DISABLE', 'TERMINATE'], DISABLED: ['ENABLE', 'TERMINATE'], TERMINATED: ['REHIRE'], MERGED: [],
};

export function IdentityDetailPage() {
  const { id = '' } = useParams();
  const qc = useQueryClient();
  const { can, me } = useAuth();
  const identity = useQuery({ queryKey: ['identity', id], queryFn: () => get<Identity>(`/identities/${id}`) });
  const history = useQuery({ queryKey: ['identity-history', id], queryFn: () => get<History[]>(`/identities/${id}/history`) });
  const assignments = useQuery({ queryKey: ['assignments', id], queryFn: () => get<Assignment[]>(`/identities/${id}/assignments`), enabled: can('role:read') });
  const roles = useQuery({ queryKey: ['roles-all'], queryFn: () => get<Page<Role>>('/roles', { size: 200 }), enabled: can('role:assign') });
  const sessions = useQuery({ queryKey: ['identity-sessions', id], queryFn: () => get<Session[]>(`/identities/${id}/sessions`), enabled: can('session:manage') });
  const [action, setAction] = useState<string | null>(null);
  const [revoke, setRevoke] = useState<Assignment | null>(null);
  const [assigning, setAssigning] = useState(false);
  const [simple, setSimple] = useState<{ title: string; run: () => Promise<unknown> } | null>(null);
  const refresh = () => qc.invalidateQueries({ queryKey: ['identity'] }).then(() => qc.invalidateQueries({ queryKey: ['identity-history', id] })).then(() => qc.invalidateQueries({ queryKey: ['assignments', id] }));
  const i = identity.data;
  const self = me?.id === id;

  return (
    <>
      <PageHeader
        title={i?.displayName ?? 'Identity'}
        subtitle={i ? `${i.username} · ${i.type}` : undefined}
        actions={i && !self && (
          <>
            {can('identity:lifecycle') && ACTIONS[i.status]?.map((a) => <Button key={a} size="small" variant="outlined" onClick={() => setAction(a)}>{a.toLowerCase()}</Button>)}
            {can('identity:lifecycle') && (i.status === 'PENDING' || i.status === 'INVITED') && <Button size="small" onClick={() => setSimple({ title: 'Send invitation email', run: () => post(`/identities/${id}/invite`) })}>Invite</Button>}
            {can('identity:lifecycle') && i.accountLinked && <Button size="small" onClick={() => setSimple({ title: 'Send password reset and require MFA re-enrolment', run: () => post(`/identities/${id}/recovery`, { resetMfa: true }) })}>Recovery</Button>}
          </>
        )}
      />
      <ErrorAlert error={identity.error} />
      {i && (
        <Grid container spacing={2} sx={{ mb: 2 }}>
          <Grid size={{ xs: 12, md: 6 }}>
            <Card variant="outlined"><CardContent>
              <Stack sx={{ gap: 0.5 }}>
                <Stack direction="row" sx={{ gap: 1 }}>Status: <StatusChip value={i.status} /></Stack>
                <Typography>Email: {i.email ?? '—'}</Typography>
                <Typography>Phone: {i.phone ?? '—'}</Typography>
                <Typography>Verification: {i.verificationState}</Typography>
                <Typography>MFA enrolled: {i.mfaEnrolled ? 'yes' : 'no'} · Account linked: {i.accountLinked ? 'yes' : 'no'}</Typography>
                <Typography>Last sign-in: {fmt(i.lastAuthenticatedAt)} · Created: {fmt(i.createdAt)}</Typography>
                <Typography variant="body2" color="text.secondary">Identity id: <code>{i.id}</code></Typography>
              </Stack>
            </CardContent></Card>
          </Grid>
          <Grid size={{ xs: 12, md: 6 }}>
            <Typography variant="subtitle1" sx={{ fontWeight: 600 }}>Lifecycle history</Typography>
            <DataTable rows={history.data} rowKey={(h) => h.changedAt + h.to} columns={[
              { key: 'to', header: 'Status', render: (h) => <StatusChip value={h.to} /> },
              { key: 'reason', header: 'Reason', render: (h) => h.reason ?? '' },
              { key: 'at', header: 'When', render: (h) => fmt(h.changedAt) },
            ]} />
          </Grid>
        </Grid>
      )}
      {can('role:read') && (
        <>
          <Stack direction="row" sx={{ justifyContent: 'space-between', mb: 1 }}>
            <Typography variant="h6" component="h2">Access</Typography>
            {can('role:assign') && !self && <Button onClick={() => setAssigning(true)}>Assign role</Button>}
          </Stack>
          <DataTable rows={assignments.data} rowKey={(a) => a.id} empty="No roles." columns={[
            { key: 'role', header: 'Role', render: (a) => <>{a.roleName} {a.privileged && <StatusChip value="HIGH" />}</> },
            { key: 'src', header: 'Source', render: (a) => a.source },
            { key: 'until', header: 'Expires', render: (a) => fmt(a.validUntil) },
            { key: 'a', header: '', render: (a) => can('role:assign') && <Button size="small" color="error" onClick={() => setRevoke(a)}>Revoke</Button> },
          ]} />
        </>
      )}
      {can('session:manage') && (
        <>
          <Stack direction="row" sx={{ justifyContent: 'space-between', mt: 3, mb: 1 }}>
            <Typography variant="h6" component="h2">Sessions</Typography>
            <Button color="error" onClick={() => setSimple({ title: 'End all sessions', run: () => post(`/identities/${id}/sessions/revoke-all`, { reason: 'administrator action' }) })}>End all</Button>
          </Stack>
          <DataTable rows={sessions.data} rowKey={(s) => s.id} empty="No active sessions." columns={[
            { key: 'ip', header: 'IP', render: (s) => s.ipAddress },
            { key: 'apps', header: 'Applications', render: (s) => s.clients.join(', ') },
            { key: 'last', header: 'Last activity', render: (s) => fmt(s.lastAccess) },
            { key: 'a', header: '', render: (s) => <Button size="small" onClick={async () => { await del(`/identities/${id}/sessions/${s.id}`); await qc.invalidateQueries({ queryKey: ['identity-sessions', id] }); }}>End</Button> },
          ]} />
        </>
      )}
      <ConfirmDialog open={!!action} danger={action === 'TERMINATE' || action === 'LOCK'} title={`${action?.toLowerCase()} ${i?.displayName}`} reasonLabel="Reason (recorded in the audit trail)" reasonRequired
        onClose={() => setAction(null)} onConfirm={async (reason) => { await post(`/identities/${id}/lifecycle`, { action, reason }); await refresh(); }} />
      <ConfirmDialog open={!!revoke} danger title={`Revoke ${revoke?.roleName}`} reasonLabel="Reason" reasonRequired onClose={() => setRevoke(null)}
        onConfirm={async (reason) => { await del(`/assignments/${revoke!.id}`, { reason }); await refresh(); }} />
      <ConfirmDialog open={!!simple} title={simple?.title ?? ''} onClose={() => setSimple(null)} onConfirm={async () => { await simple!.run(); await refresh(); }} />
      <FormDialog
        open={assigning}
        title="Assign role"
        schema={z.object({ roleId: z.string().min(1), validUntil: z.string().optional(), justification: z.string().min(3) })}
        defaults={{ roleId: '', validUntil: '', justification: '' }}
        fields={[
          { name: 'roleId', label: 'Role', type: 'select', options: (roles.data?.items ?? []).map((r) => ({ value: r.id, label: r.name })) },
          { name: 'validUntil', label: 'Valid until (optional)', type: 'datetime' },
          { name: 'justification', label: 'Justification', type: 'textarea' },
        ]}
        onClose={() => setAssigning(false)}
        onSubmit={async (v) => {
          await post(`/identities/${id}/assignments`, { ...v, validUntil: v.validUntil ? new Date(v.validUntil).toISOString() : undefined });
          await refresh();
        }}
      />
    </>
  );
}
