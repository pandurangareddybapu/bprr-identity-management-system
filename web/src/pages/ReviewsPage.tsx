import { Button, Stack } from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { get, post, type Page } from '../api/client';
import { DataTable } from '../components/DataTable';
import { ConfirmDialog, ErrorAlert, PageHeader, StatusChip } from '../components/common';

interface Item { id: string; identityId: string; roleName: string; privileged: boolean; decision: string }
interface Identity { id: string; displayName: string; username: string }

export function ReviewsPage() {
  const qc = useQueryClient();
  const items = useQuery({ queryKey: ['my-review-items'], queryFn: () => get<Page<Item>>('/governance/my-review-items', { size: 200 }) });
  const [revoke, setRevoke] = useState<Item | null>(null);
  const [error, setError] = useState<unknown>(null);
  const refresh = () => qc.invalidateQueries({ queryKey: ['my-review-items'] });
  const certify = async (i: Item) => {
    setError(null);
    try {
      await post(`/governance/review-items/${i.id}/decision`, { decision: 'CERTIFY' });
      await refresh();
    } catch (e) { setError(e); }
  };
  return (
    <>
      <PageHeader title="Access reviews" subtitle="Confirm that each person still needs their access. Unreviewed access may be removed." />
      <ErrorAlert error={items.error ?? error} />
      <DataTable
        rows={items.data?.items}
        loading={items.isLoading}
        rowKey={(i) => i.id}
        empty="No access to review right now."
        columns={[
          { key: 'who', header: 'Person', render: (i) => <PersonName id={i.identityId} /> },
          { key: 'role', header: 'Access', render: (i) => <>{i.roleName} {i.privileged && <StatusChip value="HIGH" />}</> },
          {
            key: 'actions', header: 'Decision', render: (i) => (
              <Stack direction="row" sx={{ gap: 1 }}>
                <Button size="small" variant="contained" color="success" onClick={() => certify(i)}>Keep</Button>
                <Button size="small" variant="outlined" color="error" onClick={() => setRevoke(i)}>Remove</Button>
              </Stack>
            ),
          },
        ]}
      />
      <ConfirmDialog open={!!revoke} danger title="Remove access" message={revoke?.roleName} reasonLabel="Why is this access no longer needed?" reasonRequired
        confirmLabel="Remove access" onClose={() => setRevoke(null)}
        onConfirm={async (comment) => { await post(`/governance/review-items/${revoke!.id}/decision`, { decision: 'REVOKE', comment }); await refresh(); }} />
    </>
  );
}

/** Shows a display name when the caller may read identities; falls back to the id otherwise. */
export function PersonName({ id }: { id: string }) {
  const q = useQuery({ queryKey: ['identity', id], queryFn: () => get<Identity>(`/identities/${id}`), retry: false, staleTime: 300_000 });
  return <>{q.data ? `${q.data.displayName} (${q.data.username})` : id}</>;
}
