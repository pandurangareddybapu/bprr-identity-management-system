import { Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, Stack, Typography } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { z } from 'zod';
import { get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface App { id: string; name: string; description?: string; ownerIdentityId: string; protocol: string; appType: string; status: string; riskTier: string; createdAt: string }
interface Client { id: string; clientId: string; clientType: string; redirectUris: string[]; enabled: boolean; secretRotatedAt?: string; serviceIdentityId?: string }
interface Entitlement { id: string; externalKey: string; displayName: string; privileged: boolean; active: boolean }
interface Secret { clientId: string; clientSecret?: string; note: string; issuer?: string }

const lines = (s?: string) => (s ?? '').split(/\s+/).map((x) => x.trim()).filter(Boolean);

export function ApplicationsPage() {
  const { id } = useParams();
  return id ? <ApplicationDetail id={id} /> : <ApplicationList />;
}

function ApplicationList() {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const { can, me } = useAuth();
  const [mine, setMine] = useState(!can('application:read'));
  const apps = useQuery({ queryKey: ['apps', mine], queryFn: () => get<Page<App>>('/applications', { mine, size: 100 }) });
  const [creating, setCreating] = useState(false);
  return (
    <>
      <PageHeader title="Applications" subtitle="Application catalog and developer portal"
        actions={<>
          {can('application:read') && <Button onClick={() => setMine(!mine)}>{mine ? 'Show all' : 'Show mine'}</Button>}
          {can('application:manage') && <Button variant="contained" onClick={() => setCreating(true)}>Register application</Button>}
        </>} />
      <ErrorAlert error={apps.error} />
      <DataTable rows={apps.data?.items} loading={apps.isLoading} rowKey={(a) => a.id} onRowClick={(a) => navigate(`/applications/${a.id}`)}
        empty="No applications."
        columns={[
          { key: 'name', header: 'Application', render: (a) => <><b>{a.name}</b><Typography variant="body2" color="text.secondary">{a.description}</Typography></> },
          { key: 'proto', header: 'Protocol', render: (a) => `${a.protocol} · ${a.appType}` },
          { key: 'risk', header: 'Risk tier', render: (a) => <StatusChip value={a.riskTier} /> },
          { key: 'status', header: 'Status', render: (a) => <StatusChip value={a.status} /> },
        ]} />
      <FormDialog open={creating} title="Register application"
        schema={z.object({ name: z.string().min(2).max(120), description: z.string().max(1000).optional(), ownerIdentityId: z.uuid(),
          protocol: z.enum(['OIDC', 'SAML', 'SCIM_ONLY', 'LDAP', 'API']), appType: z.enum(['WEB', 'SPA', 'NATIVE', 'SERVICE', 'API']) })}
        defaults={{ name: '', description: '', ownerIdentityId: me?.id ?? '', protocol: 'OIDC', appType: 'WEB' }}
        fields={[
          { name: 'name', label: 'Name' }, { name: 'description', label: 'Description', type: 'textarea' },
          { name: 'ownerIdentityId', label: 'Owner identity id' },
          { name: 'protocol', label: 'Protocol', type: 'select', options: ['OIDC', 'SAML', 'SCIM_ONLY', 'LDAP', 'API'].map((v) => ({ value: v, label: v })) },
          { name: 'appType', label: 'Type', type: 'select', options: ['WEB', 'SPA', 'NATIVE', 'SERVICE', 'API'].map((v) => ({ value: v, label: v })) },
        ]}
        onClose={() => setCreating(false)}
        onSubmit={async (v) => { const a = await post<App>('/applications', v); await qc.invalidateQueries({ queryKey: ['apps'] }); navigate(`/applications/${a.id}`); }} />
    </>
  );
}

function ApplicationDetail({ id }: { id: string }) {
  const qc = useQueryClient();
  const can = useAuth((s) => s.can);
  const app = useQuery({ queryKey: ['app', id], queryFn: () => get<App>(`/applications/${id}`) });
  const clients = useQuery({ queryKey: ['clients', id], queryFn: () => get<Client[]>(`/applications/${id}/clients`) });
  const ents = useQuery({ queryKey: ['ents', id], queryFn: () => get<Entitlement[]>(`/applications/${id}/entitlements`) });
  const [clientOpen, setClientOpen] = useState(false);
  const [entOpen, setEntOpen] = useState(false);
  const [secret, setSecret] = useState<Secret | null>(null);
  const [transition, setTransition] = useState<string | null>(null);
  const [rotate, setRotate] = useState<Client | null>(null);
  const a = app.data;
  const next = a ? ({ DRAFT: ['ACTIVE', 'DECOMMISSIONED'], ACTIVE: ['DEPRECATED', 'DECOMMISSIONED'], DEPRECATED: ['ACTIVE', 'DECOMMISSIONED'] } as Record<string, string[]>)[a.status] ?? [] : [];
  return (
    <>
      <PageHeader title={a?.name ?? 'Application'} subtitle={a ? `${a.protocol} · ${a.appType} · created ${fmt(a.createdAt)}` : undefined}
        actions={can('application:manage') && next.map((s) => <Button key={s} variant="outlined" color={s === 'DECOMMISSIONED' ? 'error' : 'primary'} onClick={() => setTransition(s)}>{s.toLowerCase()}</Button>)} />
      <ErrorAlert error={app.error} />
      {a && <Stack direction="row" sx={{ gap: 1, mb: 2 }}>Status: <StatusChip value={a.status} /> Risk: <StatusChip value={a.riskTier} /></Stack>}
      <Stack direction="row" sx={{ justifyContent: 'space-between', mb: 1 }}><Typography variant="h6" component="h2">OAuth / OIDC clients</Typography>
        {a?.status !== 'DECOMMISSIONED' && <Button onClick={() => setClientOpen(true)}>Add client</Button>}</Stack>
      <DataTable rows={clients.data} rowKey={(c) => c.id} empty="No clients."
        columns={[
          { key: 'id', header: 'Client id', render: (c) => <code>{c.clientId}</code> },
          { key: 'type', header: 'Type', render: (c) => c.clientType },
          { key: 'uris', header: 'Redirect URIs', render: (c) => c.redirectUris.join(' ') || '—' },
          { key: 'rot', header: 'Secret rotated', render: (c) => fmt(c.secretRotatedAt) },
          { key: 'en', header: 'Enabled', render: (c) => <StatusChip value={c.enabled ? 'ACTIVE' : 'DISABLED'} /> },
          { key: 'a', header: '', render: (c) => c.clientType !== 'PUBLIC' && <Button size="small" onClick={() => setRotate(c)}>Rotate secret</Button> },
        ]} />
      <Stack direction="row" sx={{ justifyContent: 'space-between', mt: 3, mb: 1 }}><Typography variant="h6" component="h2">Entitlements</Typography>
        {a?.status !== 'DECOMMISSIONED' && <Button onClick={() => setEntOpen(true)}>Add entitlement</Button>}</Stack>
      <DataTable rows={ents.data} rowKey={(e) => e.id} empty="No entitlements. Map entitlements to roles to drive provisioning."
        columns={[
          { key: 'key', header: 'External key', render: (e) => <code>{e.externalKey}</code> },
          { key: 'name', header: 'Name', render: (e) => e.displayName },
          { key: 'priv', header: 'Privileged', render: (e) => (e.privileged ? 'yes' : 'no') },
          { key: 'st', header: 'Status', render: (e) => <StatusChip value={e.active ? 'ACTIVE' : 'DISABLED'} /> },
        ]} />
      <FormDialog open={clientOpen} title="Add OAuth client"
        schema={z.object({ clientId: z.string().regex(/^[a-z0-9][a-z0-9-]{2,62}$/, '3-63 lowercase letters, digits, -'), clientType: z.enum(['PUBLIC', 'CONFIDENTIAL', 'MACHINE_TO_MACHINE']),
          redirectUris: z.string().optional(), webOrigins: z.string().optional(), postLogout: z.string().optional() })}
        defaults={{ clientId: '', clientType: 'CONFIDENTIAL', redirectUris: '', webOrigins: '', postLogout: '' }}
        fields={[
          { name: 'clientId', label: 'Client id' },
          { name: 'clientType', label: 'Type', type: 'select', options: [{ value: 'PUBLIC', label: 'Public (SPA/native, PKCE)' }, { value: 'CONFIDENTIAL', label: 'Confidential (server web app)' }, { value: 'MACHINE_TO_MACHINE', label: 'Machine-to-machine (client credentials)' }] },
          { name: 'redirectUris', label: 'Redirect URIs (space separated, exact match)', type: 'textarea' },
          { name: 'webOrigins', label: 'Web origins (space separated)' },
          { name: 'postLogout', label: 'Post-logout redirect URIs (space separated)' },
        ]}
        onClose={() => setClientOpen(false)}
        onSubmit={async (v) => {
          const res = await post<{ clientSecret?: string; note: string; issuer: string; client: Client }>(`/applications/${id}/clients`,
            { clientId: v.clientId, clientType: v.clientType, redirectUris: lines(v.redirectUris), webOrigins: lines(v.webOrigins), postLogoutRedirectUris: lines(v.postLogout) });
          setSecret({ clientId: res.client.clientId, clientSecret: res.clientSecret, note: res.note, issuer: res.issuer });
          await qc.invalidateQueries({ queryKey: ['clients', id] });
        }} />
      <FormDialog open={entOpen} title="Add entitlement"
        schema={z.object({ externalKey: z.string().min(1).max(255), displayName: z.string().min(1).max(200), description: z.string().max(1000).optional(), privileged: z.boolean() })}
        defaults={{ externalKey: '', displayName: '', description: '', privileged: false }}
        fields={[
          { name: 'externalKey', label: 'External key (target group id / DN / midPoint role OID)' },
          { name: 'displayName', label: 'Display name' }, { name: 'description', label: 'Description' },
          { name: 'privileged', label: 'Privileged entitlement', type: 'checkbox' },
        ]}
        onClose={() => setEntOpen(false)}
        onSubmit={async (v) => { await post(`/applications/${id}/entitlements`, v); await qc.invalidateQueries({ queryKey: ['ents', id] }); }} />
      <ConfirmDialog open={!!transition} danger={transition === 'DECOMMISSIONED'} title={`Change status to ${transition}`}
        message={transition === 'DECOMMISSIONED' ? 'All clients will be disabled, roles retired and access revoked. This cannot be undone.' : undefined}
        reasonLabel="Reason" reasonRequired onClose={() => setTransition(null)}
        onConfirm={async (reason) => { await post(`/applications/${id}/status`, { status: transition, reason }); await qc.invalidateQueries({ queryKey: ['app', id] }); }} />
      <ConfirmDialog open={!!rotate} title={`Rotate secret of ${rotate?.clientId}`} message="The current secret stops working immediately." onClose={() => setRotate(null)}
        onConfirm={async () => { const s = await post<Secret>(`/applications/${id}/clients/${rotate!.id}/rotate-secret`); setSecret(s); await qc.invalidateQueries({ queryKey: ['clients', id] }); }} />
      <Dialog open={!!secret} onClose={() => setSecret(null)} fullWidth maxWidth="sm">
        <DialogTitle>Client {secret?.clientId}</DialogTitle>
        <DialogContent>
          <Alert severity={secret?.clientSecret ? 'warning' : 'info'} sx={{ mb: 2 }}>{secret?.note}</Alert>
          {secret?.issuer && <Typography>Issuer: <code>{secret.issuer}</code></Typography>}
          {secret?.clientSecret && <Typography sx={{ wordBreak: 'break-all' }}>Secret: <code>{secret.clientSecret}</code></Typography>}
        </DialogContent>
        <DialogActions>
          {secret?.clientSecret && <Button onClick={() => void navigator.clipboard.writeText(secret.clientSecret!)}>Copy secret</Button>}
          <Button variant="contained" onClick={() => setSecret(null)}>I have stored it</Button>
        </DialogActions>
      </Dialog>
    </>
  );
}
