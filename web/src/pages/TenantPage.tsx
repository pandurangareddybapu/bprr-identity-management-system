import { Button, Card, CardContent, Stack, TextField, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { get, patch, post } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ErrorAlert, PageHeader, fmt } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Policy { auditRetentionDays: number; dormantAfterDays: number; maxConcurrentSessions: number; mfaRequired: boolean; allowLocalhostRedirects: boolean; maxIdentities: number; breakGlassMaxMinutes: number }
interface Tenant { id: string; slug: string; name: string; realm: string; kind: string; selfRegistration: boolean; policy: Policy }
interface Domain { id: string; domain: string; txtRecordName: string; txtRecordValue: string; verifiedAt?: string }

const policySchema = z.object({
  auditRetentionDays: z.coerce.number().int().min(365).max(3650),
  dormantAfterDays: z.coerce.number().int().min(7),
  maxConcurrentSessions: z.coerce.number().int().min(1).max(100),
  breakGlassMaxMinutes: z.coerce.number().int().min(15).max(1440),
  mfaRequired: z.boolean(),
  allowLocalhostRedirects: z.boolean(),
  selfRegistration: z.boolean(),
});

export function TenantPage() {
  const qc = useQueryClient();
  const tenant = useQuery({ queryKey: ['tenant'], queryFn: () => get<Tenant>('/tenant') });
  const domains = useQuery({ queryKey: ['domains'], queryFn: () => get<Domain[]>('/tenant/domains') });
  const [editing, setEditing] = useState(false);
  const [domain, setDomain] = useState('');
  const act = useMutation({ mutationFn: (fn: () => Promise<unknown>) => fn(), onSuccess: () => qc.invalidateQueries({ queryKey: ['domains'] }) });
  const t = tenant.data;
  return (
    <>
      <PageHeader title="Tenant settings" actions={<Button variant="outlined" onClick={() => setEditing(true)} disabled={!t}>Edit security policy</Button>} />
      <ErrorAlert error={tenant.error ?? act.error} />
      {t && (
        <Card variant="outlined" sx={{ mb: 3 }}><CardContent>
          <Typography variant="h6" component="h2">{t.name}</Typography>
          <Typography color="text.secondary">Organisation id: {t.slug} · realm {t.realm} · {t.kind}</Typography>
          <Typography sx={{ mt: 1 }}>MFA required: {t.policy.mfaRequired ? 'yes' : 'no'} · Max concurrent sessions: {t.policy.maxConcurrentSessions} · Dormant after {t.policy.dormantAfterDays} days</Typography>
          <Typography>Audit retention: {t.policy.auditRetentionDays} days · Break-glass max: {t.policy.breakGlassMaxMinutes} min · Identity quota: {t.policy.maxIdentities}</Typography>
          <Typography>Self-registration: {t.selfRegistration ? 'enabled' : 'disabled'}</Typography>
        </CardContent></Card>
      )}
      <Typography variant="h6" component="h2" sx={{ mb: 1 }}>Domains</Typography>
      <Stack direction="row" component="form" onSubmit={(e) => { e.preventDefault(); act.mutate(() => post('/tenant/domains', { domain }).then(() => setDomain(''))); }} sx={{ gap: 1, mb: 1 }}>
        <TextField size="small" label="Domain (e.g. example.com)" value={domain} onChange={(e) => setDomain(e.target.value)} />
        <Button type="submit" variant="outlined" disabled={!domain}>Add domain</Button>
      </Stack>
      <DataTable rows={domains.data} rowKey={(d) => d.id} empty="No domains."
        columns={[
          { key: 'd', header: 'Domain', render: (d) => d.domain },
          { key: 'txt', header: 'Verification TXT record', render: (d) => <code>{d.txtRecordName} = {d.txtRecordValue}</code> },
          { key: 'v', header: 'Verified', render: (d) => fmt(d.verifiedAt) },
          { key: 'a', header: '', render: (d) => !d.verifiedAt && <Button size="small" onClick={() => act.mutate(() => post(`/tenant/domains/${d.id}/verify`))}>Verify</Button> },
        ]} />
      {t && <FormDialog open={editing} title="Security policy" schema={policySchema}
        defaults={{ ...t.policy, selfRegistration: t.selfRegistration }}
        fields={[
          { name: 'auditRetentionDays', label: 'Audit retention (days)', type: 'number' },
          { name: 'dormantAfterDays', label: 'Flag accounts dormant after (days)', type: 'number' },
          { name: 'maxConcurrentSessions', label: 'Max concurrent sessions per user', type: 'number' },
          { name: 'breakGlassMaxMinutes', label: 'Max elevation duration (minutes)', type: 'number' },
          { name: 'mfaRequired', label: 'Require MFA enrolment for new accounts', type: 'checkbox' },
          { name: 'allowLocalhostRedirects', label: 'Allow http://localhost redirect URIs (development tenants only)', type: 'checkbox' },
          { name: 'selfRegistration', label: 'Allow customer self-registration', type: 'checkbox' },
        ]}
        onClose={() => setEditing(false)}
        onSubmit={async ({ selfRegistration, ...p }) => { await patch('/tenant', { policy: { ...p, maxIdentities: t.policy.maxIdentities }, selfRegistration }); await qc.invalidateQueries({ queryKey: ['tenant'] }); }} />}
    </>
  );
}
