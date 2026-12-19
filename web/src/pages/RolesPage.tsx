import { Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, Grid, Stack, Typography } from '@mui/material';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { get, patch, post, put, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { DataTable } from '../components/DataTable';
import { ErrorAlert, PageHeader, StatusChip } from '../components/common';
import { FormDialog } from '../components/FormDialog';

interface Role { id: string; name: string; description?: string; type: string; requestable: boolean; privileged: boolean; status: string; system: boolean; permissionIds: string[]; maxAssignmentDays?: number; ownerIdentityId?: string }
interface Permission { id: string; key: string; description?: string; system: boolean }
interface SodRule { id: string; name: string; roleAId: string; roleBId: string; severity: string; active: boolean; mitigationAllowed: boolean }

const roleSchema = z.object({
  name: z.string().min(2).max(120),
  description: z.string().max(1000).optional(),
  type: z.enum(['BUSINESS', 'APPLICATION', 'PRIVILEGED']),
  ownerIdentityId: z.uuid().or(z.literal('')).optional(),
  requestable: z.boolean(),
  privileged: z.boolean(),
  maxAssignmentDays: z.coerce.number().int().positive().optional().or(z.literal('').transform(() => undefined)),
});

export function RolesPage() {
  const qc = useQueryClient();
  const can = useAuth((s) => s.can);
  const roles = useQuery({ queryKey: ['roles-all'], queryFn: () => get<Page<Role>>('/roles', { size: 200 }) });
  const permissions = useQuery({ queryKey: ['permissions'], queryFn: () => get<Permission[]>('/permissions') });
  const sod = useQuery({ queryKey: ['sod'], queryFn: () => get<SodRule[]>('/sod/rules') });
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState<Role | null>(null);
  const [sodOpen, setSodOpen] = useState(false);
  const refresh = () => qc.invalidateQueries({ queryKey: ['roles-all'] });
  const roleName = (id: string) => roles.data?.items.find((r) => r.id === id)?.name ?? id;
  const toggleSod = useMutation({ mutationFn: (r: SodRule) => patch(`/sod/rules/${r.id}?active=${!r.active}`), onSuccess: () => qc.invalidateQueries({ queryKey: ['sod'] }) });

  return (
    <>
      <PageHeader title="Roles & policies" subtitle="RBAC roles, permissions and separation-of-duties rules"
        actions={can('role:manage') && <><Button variant="contained" onClick={() => setCreating(true)}>New role</Button><Button onClick={() => setSodOpen(true)}>New SoD rule</Button></>} />
      <ErrorAlert error={roles.error ?? toggleSod.error} />
      <DataTable rows={roles.data?.items} loading={roles.isLoading} rowKey={(r) => r.id}
        onRowClick={can('role:manage') ? (r) => !r.system && setEditing(r) : undefined}
        columns={[
          { key: 'name', header: 'Role', render: (r) => <><b>{r.name}</b>{r.description && <Typography variant="body2" color="text.secondary">{r.description}</Typography>}</> },
          { key: 'type', header: 'Type', render: (r) => r.type },
          { key: 'perm', header: 'Permissions', render: (r) => r.permissionIds.length },
          { key: 'flags', header: 'Flags', render: (r) => [r.requestable && 'requestable', r.privileged && 'privileged', r.system && 'built-in'].filter(Boolean).join(', ') },
          { key: 'status', header: 'Status', render: (r) => <StatusChip value={r.status} /> },
        ]} />
      <Typography variant="h6" component="h2" sx={{ mt: 3, mb: 1 }}>Separation-of-duties rules</Typography>
      <DataTable rows={sod.data} rowKey={(r) => r.id} empty="No SoD rules defined."
        columns={[
          { key: 'name', header: 'Rule', render: (r) => r.name },
          { key: 'roles', header: 'Conflicting roles', render: (r) => `${roleName(r.roleAId)} ⟷ ${roleName(r.roleBId)}` },
          { key: 'sev', header: 'Severity', render: (r) => <StatusChip value={r.severity} /> },
          { key: 'mit', header: 'Exceptions', render: (r) => (r.mitigationAllowed ? 'allowed' : 'never') },
          { key: 'a', header: 'Active', render: (r) => <Checkbox checked={r.active} disabled={!can('role:manage')} onChange={() => toggleSod.mutate(r)} slotProps={{ input: { 'aria-label': `Rule ${r.name} active` } }} /> },
        ]} />
      <FormDialog open={creating} title="New role" schema={roleSchema}
        defaults={{ name: '', description: '', type: 'BUSINESS', ownerIdentityId: '', requestable: false, privileged: false, maxAssignmentDays: undefined }}
        fields={[
          { name: 'name', label: 'Name' }, { name: 'description', label: 'Description', type: 'textarea' },
          { name: 'type', label: 'Type', type: 'select', options: ['BUSINESS', 'APPLICATION', 'PRIVILEGED'].map((t) => ({ value: t, label: t })) },
          { name: 'ownerIdentityId', label: 'Owner (approver) identity id' },
          { name: 'maxAssignmentDays', label: 'Maximum assignment days (optional)', type: 'number' },
          { name: 'requestable', label: 'Requestable in the access catalog', type: 'checkbox' },
          { name: 'privileged', label: 'Privileged (extra approval, MFA, reviews)', type: 'checkbox' },
        ]}
        onClose={() => setCreating(false)}
        onSubmit={async (v) => { await post('/roles', { ...v, ownerIdentityId: v.ownerIdentityId || undefined }); await refresh(); }} />
      <FormDialog open={sodOpen} title="New separation-of-duties rule"
        schema={z.object({ name: z.string().min(3), roleAId: z.string().min(1), roleBId: z.string().min(1), severity: z.enum(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']), mitigationAllowed: z.boolean() })}
        defaults={{ name: '', roleAId: '', roleBId: '', severity: 'HIGH', mitigationAllowed: false }}
        fields={[
          { name: 'name', label: 'Rule name' },
          { name: 'roleAId', label: 'Role A', type: 'select', options: (roles.data?.items ?? []).map((r) => ({ value: r.id, label: r.name })) },
          { name: 'roleBId', label: 'Role B', type: 'select', options: (roles.data?.items ?? []).map((r) => ({ value: r.id, label: r.name })) },
          { name: 'severity', label: 'Severity (HIGH/CRITICAL block assignment)', type: 'select', options: ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((s) => ({ value: s, label: s })) },
          { name: 'mitigationAllowed', label: 'Allow approved, time-bound exceptions', type: 'checkbox' },
        ]}
        onClose={() => setSodOpen(false)}
        onSubmit={async (v) => { await post('/sod/rules', v); await qc.invalidateQueries({ queryKey: ['sod'] }); }} />
      {editing && <PermissionsDialog role={editing} permissions={permissions.data ?? []} onClose={() => setEditing(null)} onSaved={refresh} />}
    </>
  );
}

function PermissionsDialog({ role, permissions, onClose, onSaved }: { role: Role; permissions: Permission[]; onClose: () => void; onSaved: () => void }) {
  const [selected, setSelected] = useState<Set<string>>(new Set(permissions.filter((p) => role.permissionIds.includes(p.id)).map((p) => p.key)));
  const save = useMutation({ mutationFn: () => put(`/roles/${role.id}/permissions`, { permissions: [...selected] }), onSuccess: () => { onSaved(); onClose(); } });
  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="md">
      <DialogTitle>Permissions of {role.name}</DialogTitle>
      <DialogContent>
        <ErrorAlert error={save.error} />
        <Grid container>
          {permissions.map((p) => (
            <Grid key={p.id} size={{ xs: 12, sm: 6, md: 4 }}>
              <FormControlLabel label={<Stack><span>{p.key}</span></Stack>} control={
                <Checkbox checked={selected.has(p.key)} onChange={(e) => setSelected((s) => { const n = new Set(s); if (e.target.checked) n.add(p.key); else n.delete(p.key); return n; })} />} />
            </Grid>
          ))}
        </Grid>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>Cancel</Button>
        <Button variant="contained" onClick={() => save.mutate()} disabled={save.isPending}>Save permissions</Button>
      </DialogActions>
    </Dialog>
  );
}
