import { Alert, Button, Card, CardContent, Grid, Stack, Switch, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { get, patch, post, put } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Identity { id: string; username: string; displayName: string; givenName?: string; familyName?: string; email?: string; phone?: string; locale: string; timezone: string; type: string; status: string; mfaEnrolled: boolean; lastAuthenticatedAt?: string }
interface Consent { purposeKey: string; purposeVersion: number; title: string; required: boolean; status: string; recordedAt?: string; upToDate: boolean }
interface Dsr { id: string; type: string; status: string; createdAt: string; dueAt: string; exportData?: unknown; rejectionReason?: string }

const profileSchema = z.object({
  displayName: z.string().max(200).optional(),
  phone: z.string().regex(/^\+?[0-9 ()-]{6,20}$/, 'Invalid phone number').or(z.literal('')).optional(),
  locale: z.string().max(16).optional(),
  timezone: z.string().max(64).optional(),
});

export function ProfilePage() {
  const qc = useQueryClient();
  const config = useAuth((s) => s.config);
  const me = useQuery({ queryKey: ['me'], queryFn: () => get<Identity>('/me') });
  const consents = useQuery({ queryKey: ['consents'], queryFn: () => get<Consent[]>('/me/consents') });
  const dsrs = useQuery({ queryKey: ['dsr'], queryFn: () => get<Dsr[]>('/me/privacy-requests') });
  const [editing, setEditing] = useState(false);
  const [erase, setErase] = useState(false);
  const consentMutation = useMutation({
    mutationFn: (v: { key: string; granted: boolean }) => put(`/me/consents/${v.key}`, { granted: v.granted }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['consents'] }),
  });
  const exportData = useMutation({
    mutationFn: () => post<Dsr>('/privacy/requests', { type: 'EXPORT' }),
    onSuccess: (r) => {
      const blob = new Blob([JSON.stringify(r.exportData, null, 2)], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = 'my-bprr-data.json';
      a.click();
      void qc.invalidateQueries({ queryKey: ['dsr'] });
    },
  });
  const i = me.data;

  return (
    <>
      <PageHeader title="My profile & privacy" actions={<Button variant="outlined" onClick={() => setEditing(true)} disabled={!i}>Edit profile</Button>} />
      <ErrorAlert error={me.error ?? consentMutation.error ?? exportData.error} />
      {i && (
        <Grid container spacing={2}>
          <Grid size={{ xs: 12, md: 6 }}>
            <Card variant="outlined"><CardContent>
              <Typography variant="h6" component="h2">{i.displayName}</Typography>
              <Typography color="text.secondary">{i.username} · {i.type}</Typography>
              <Stack sx={{ mt: 2, gap: 0.5 }}>
                <Typography>Email: {i.email ?? '—'}</Typography>
                <Typography>Phone: {i.phone ?? '—'}</Typography>
                <Typography>Locale / time zone: {i.locale} / {i.timezone}</Typography>
                <Typography>Last sign-in: {fmt(i.lastAuthenticatedAt)}</Typography>
                <Stack direction="row" sx={{ gap: 1, alignItems: 'center' }}>Status: <StatusChip value={i.status} /></Stack>
              </Stack>
            </CardContent></Card>
          </Grid>
          <Grid size={{ xs: 12, md: 6 }}>
            <Card variant="outlined"><CardContent>
              <Typography variant="h6" component="h2">Sign-in security</Typography>
              {!i.mfaEnrolled && <Alert severity="warning" sx={{ my: 1 }}>Multi-factor authentication is not set up.</Alert>}
              <Typography sx={{ my: 1 }}>Passwords, one-time codes, passkeys and recovery are managed on your organisation's secure account page.</Typography>
              <Button variant="contained" href={`${config?.issuer}/account/#/security/signingin`} target="_blank" rel="noopener noreferrer">
                Manage password, MFA &amp; passkeys
              </Button>
            </CardContent></Card>
          </Grid>
        </Grid>
      )}

      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>Consents</Typography>
      <DataTable
        rows={consents.data}
        loading={consents.isLoading}
        rowKey={(c) => c.purposeKey}
        empty="Your organisation has not published any consent purposes."
        columns={[
          { key: 'title', header: 'Purpose', render: (c) => `${c.title}${c.required ? ' (required)' : ''}` },
          { key: 'version', header: 'Version', render: (c) => c.purposeVersion },
          { key: 'status', header: 'Status', render: (c) => <StatusChip value={c.upToDate ? 'GRANTED' : c.status === 'GRANTED' ? 'PENDING' : c.status} /> },
          { key: 'at', header: 'Recorded', render: (c) => fmt(c.recordedAt) },
          {
            key: 'toggle', header: 'Consent', render: (c) => (
              <Switch
                checked={c.upToDate}
                disabled={consentMutation.isPending || (c.required && c.upToDate)}
                onChange={(e) => consentMutation.mutate({ key: c.purposeKey, granted: e.target.checked })}
                slotProps={{ input: { 'aria-label': `Consent to ${c.title}` } }}
              />
            ),
          },
        ]}
      />

      <Stack direction="row" sx={{ justifyContent: 'space-between', mt: 3, mb: 1 }}>
        <Typography variant="h6" component="h2">Privacy requests</Typography>
        <Stack direction="row" sx={{ gap: 1 }}>
          <Button onClick={() => exportData.mutate()} disabled={exportData.isPending}>Download my data</Button>
          <Button color="error" onClick={() => setErase(true)}>Request erasure</Button>
        </Stack>
      </Stack>
      <DataTable
        rows={dsrs.data}
        rowKey={(d) => d.id}
        empty="No privacy requests."
        columns={[
          { key: 'type', header: 'Type', render: (d) => d.type },
          { key: 'status', header: 'Status', render: (d) => <StatusChip value={d.status} /> },
          { key: 'created', header: 'Submitted', render: (d) => fmt(d.createdAt) },
          { key: 'due', header: 'Due', render: (d) => fmt(d.dueAt) },
          { key: 'note', header: 'Note', render: (d) => d.rejectionReason ?? '' },
        ]}
      />

      {i && (
        <FormDialog
          open={editing}
          title="Edit profile"
          schema={profileSchema}
          defaults={{ displayName: i.displayName, phone: i.phone ?? '', locale: i.locale, timezone: i.timezone }}
          fields={[
            { name: 'displayName', label: 'Display name' },
            { name: 'phone', label: 'Phone' },
            { name: 'locale', label: 'Locale', helper: 'e.g. en, en-GB' },
            { name: 'timezone', label: 'Time zone', helper: 'IANA name, e.g. Europe/London' },
          ]}
          onClose={() => setEditing(false)}
          onSubmit={async (v) => {
            await patch('/me/profile', { ...v, phone: v.phone || undefined });
            await qc.invalidateQueries({ queryKey: ['me'] });
          }}
        />
      )}
      <ConfirmDialog
        open={erase}
        danger
        title="Request erasure of your personal data"
        message="A privacy officer must approve erasure. Your account will then be closed and your personal data removed; pseudonymous audit records are retained as required by law."
        reasonLabel="Details (optional)"
        confirmLabel="Submit erasure request"
        onClose={() => setErase(false)}
        onConfirm={async (details) => {
          await post('/privacy/requests', { type: 'ERASURE', details });
          await qc.invalidateQueries({ queryKey: ['dsr'] });
        }}
      />
    </>
  );
}
