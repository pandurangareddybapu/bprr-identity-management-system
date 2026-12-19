import { Button, Stack, Typography } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { get, post } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Tenant { id: string; slug: string; name: string; realm: string; status: string; kind: string; provisioningError?: string; createdAt: string }

export function PlatformPage() {
  const qc = useQueryClient();
  const tenants = useQuery({ queryKey: ['platform-tenants'], queryFn: () => get<Tenant[]>('/platform/tenants') });
  const [onboarding, setOnboarding] = useState(false);
  const [action, setAction] = useState<{ t: Tenant; op: string } | null>(null);
  const refresh = () => qc.invalidateQueries({ queryKey: ['platform-tenants'] });
  return (
    <>
      <PageHeader title="Tenants" subtitle="Platform operators manage tenant lifecycle only; tenant business data is not accessible here."
        actions={<Button variant="contained" onClick={() => setOnboarding(true)}>Onboard tenant</Button>} />
      <ErrorAlert error={tenants.error} />
      <DataTable rows={tenants.data} loading={tenants.isLoading} rowKey={(t) => t.id}
        columns={[
          { key: 'n', header: 'Tenant', render: (t) => <><b>{t.name}</b><Typography variant="body2" color="text.secondary">{t.slug} · realm {t.realm}</Typography></> },
          { key: 'k', header: 'Kind', render: (t) => t.kind },
          { key: 's', header: 'Status', render: (t) => <><StatusChip value={t.status} /> {t.provisioningError && <Typography variant="body2" color="error">{t.provisioningError}</Typography>}</> },
          { key: 'c', header: 'Created', render: (t) => fmt(t.createdAt) },
          {
            key: 'a', header: '', render: (t) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                {t.status === 'PROVISIONING_FAILED' && <Button size="small" onClick={() => setAction({ t, op: 'retry' })}>Retry</Button>}
                {t.status === 'ACTIVE' && <Button size="small" color="warning" onClick={() => setAction({ t, op: 'suspend' })}>Suspend</Button>}
                {t.status === 'SUSPENDED' && <Button size="small" onClick={() => setAction({ t, op: 'reactivate' })}>Reactivate</Button>}
                {t.status === 'SUSPENDED' && <Button size="small" color="error" onClick={() => setAction({ t, op: 'decommission' })}>Decommission</Button>}
              </Stack>
            ),
          },
        ]} />
      <FormDialog open={onboarding} title="Onboard tenant"
        schema={z.object({ slug: z.string().regex(/^[a-z][a-z0-9-]{2,39}$/, '3-40 lowercase letters, digits, -'), name: z.string().min(2).max(120),
          kind: z.enum(['WORKFORCE', 'CUSTOMER', 'PARTNER', 'MIXED']), primaryDomain: z.string().optional(), adminEmail: z.email(),
          adminGivenName: z.string().optional(), adminFamilyName: z.string().optional(), selfRegistration: z.boolean() })}
        defaults={{ slug: '', name: '', kind: 'WORKFORCE', primaryDomain: '', adminEmail: '', adminGivenName: '', adminFamilyName: '', selfRegistration: false }}
        fields={[
          { name: 'slug', label: 'Organisation id (slug)' }, { name: 'name', label: 'Display name' },
          { name: 'kind', label: 'Kind', type: 'select', options: ['WORKFORCE', 'CUSTOMER', 'PARTNER', 'MIXED'].map((k) => ({ value: k, label: k })) },
          { name: 'primaryDomain', label: 'Primary domain (optional)' },
          { name: 'adminEmail', label: 'First administrator email', type: 'email' },
          { name: 'adminGivenName', label: 'Administrator given name' }, { name: 'adminFamilyName', label: 'Administrator family name' },
          { name: 'selfRegistration', label: 'Allow self-registration (customer tenants)', type: 'checkbox' },
        ]}
        submitLabel="Onboard"
        onClose={() => setOnboarding(false)}
        onSubmit={async (v) => { await post('/platform/tenants', { ...v, primaryDomain: v.primaryDomain || undefined }); await refresh(); }} />
      <ConfirmDialog open={!!action} danger={action?.op !== 'reactivate' && action?.op !== 'retry'} title={`${action?.op} ${action?.t.name}`}
        reasonLabel={action?.op === 'suspend' ? 'Reason' : undefined} reasonRequired={action?.op === 'suspend'} onClose={() => setAction(null)}
        onConfirm={async (reason) => { await post(`/platform/tenants/${action!.t.id}/${action!.op}`, action!.op === 'suspend' ? { reason } : undefined); await refresh(); }} />
    </>
  );
}
