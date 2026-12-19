import { Card, CardActionArea, CardContent, Grid, Typography } from '@mui/material';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { get, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { ErrorAlert, PageHeader } from '../components/common';

function Tile({ label, value, to }: { label: string; value: string | number | undefined; to?: string }) {
  const body = (
    <CardContent>
      <Typography color="text.secondary" variant="body2">{label}</Typography>
      <Typography variant="h4" component="p">{value ?? '—'}</Typography>
    </CardContent>
  );
  return (
    <Grid size={{ xs: 12, sm: 6, md: 3 }}>
      <Card variant="outlined">{to ? <CardActionArea component={Link} to={to}>{body}</CardActionArea> : body}</Card>
    </Grid>
  );
}

export function DashboardPage() {
  const { me, can, platformOperator } = useAuth();
  const tasks = useQuery({ queryKey: ['tasks', 'PENDING'], queryFn: () => get<Page<unknown>>('/approvals/tasks', { status: 'PENDING', size: 1 }), enabled: !platformOperator });
  const reviews = useQuery({ queryKey: ['my-review-items'], queryFn: () => get<Page<unknown>>('/governance/my-review-items', { size: 1 }), enabled: !platformOperator });
  const requests = useQuery({ queryKey: ['my-requests'], queryFn: () => get<Page<unknown>>('/access-requests/mine', { size: 1 }), enabled: !platformOperator });
  const summary = useQuery({ queryKey: ['summary'], queryFn: () => get<Record<string, number>>('/reports/summary'), enabled: can('report:read') });
  const platform = useQuery({ queryKey: ['platform-ops'], queryFn: () => get<Record<string, unknown>>('/platform/operations'), enabled: platformOperator });

  if (platformOperator) {
    return (
      <>
        <PageHeader title="Platform overview" />
        <ErrorAlert error={platform.error} />
        <Grid container spacing={2}>
          <Tile label="Platform health" value={String(platform.data?.health ?? '—')} />
          <Tile label="Undelivered domain events" value={platform.data?.outboxIncomplete as number} />
          <Tile label="Dead provisioning jobs" value={platform.data?.deadProvisioningJobs as number} />
          <Tile label="Dead notifications" value={platform.data?.deadNotifications as number} />
        </Grid>
      </>
    );
  }
  const s = summary.data;
  return (
    <>
      <PageHeader title={`Welcome, ${me?.displayName ?? ''}`} subtitle="Your tasks and your organisation at a glance" />
      <Grid container spacing={2} sx={{ mb: 3 }}>
        <Tile label="Approvals waiting for me" value={tasks.data?.totalItems} to="/approvals" />
        <Tile label="Access items to review" value={reviews.data?.totalItems} to="/reviews" />
        <Tile label="My access requests" value={requests.data?.totalItems} to="/my-access" />
      </Grid>
      {s && (
        <>
          <Typography variant="h6" component="h2" sx={{ mb: 1 }}>Organisation</Typography>
          <ErrorAlert error={summary.error} />
          <Grid container spacing={2}>
            <Tile label="Active identities" value={s.activeIdentities} to="/identities" />
            <Tile label="MFA adoption" value={`${s.mfaEnrolledPct}%`} to="/reports" />
            <Tile label="Privileged identities" value={s.privilegedIdentities} />
            <Tile label="Active applications" value={s.applications} to="/applications" />
            <Tile label="Pending access requests" value={s.pendingAccessRequests} />
            <Tile label="Overdue approvals" value={s.overdueApprovals} />
            <Tile label="Open governance findings" value={s.openFindings} to="/governance" />
            <Tile label="Open security alerts" value={s.openRiskAlerts} to="/security-ops" />
            <Tile label="Failed provisioning jobs" value={s.failedProvisioningJobs} to="/provisioning" />
            <Tile label="Sign-ins (24h)" value={s.loginsLast24h} />
            <Tile label="Failed sign-ins (24h)" value={s.failedLoginsLast24h} />
          </Grid>
        </>
      )}
    </>
  );
}
