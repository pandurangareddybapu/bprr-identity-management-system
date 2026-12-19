import {
  Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField, Typography,
} from '@mui/material';
import { useState, type ReactNode } from 'react';
import { errorMessage } from '../api/client';

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: ReactNode }) {
  return (
    <Stack direction={{ xs: 'column', sm: 'row' }} sx={{ justifyContent: 'space-between', alignItems: { sm: 'center' }, mb: 2, gap: 1 }}>
      <Box>
        <Typography variant="h5" component="h1">{title}</Typography>
        {subtitle && <Typography color="text.secondary">{subtitle}</Typography>}
      </Box>
      {actions && <Stack direction="row" sx={{ gap: 1, flexWrap: 'wrap' }}>{actions}</Stack>}
    </Stack>
  );
}

export function ErrorAlert({ error }: { error: unknown }) {
  if (!error) return null;
  return <Alert severity="error" sx={{ mb: 2 }}>{errorMessage(error)}</Alert>;
}

const statusColor: Record<string, 'success' | 'warning' | 'error' | 'default' | 'info'> = {
  ACTIVE: 'success', APPROVED: 'success', FULFILLED: 'success', SUCCEEDED: 'success', COMPLETED: 'success',
  CERTIFY: 'success', SENT: 'success', DELIVERED: 'success', RESOLVED: 'success', GRANTED: 'success',
  PENDING: 'warning', PENDING_APPROVAL: 'warning', INVITED: 'info', RUNNING: 'info', DRAFT: 'default',
  SUSPENDED: 'warning', LOCKED: 'error', DISABLED: 'default', TERMINATED: 'default', REJECTED: 'error',
  REVOKE: 'error', DEAD: 'error', FAILED: 'error', OPEN: 'error', HIGH: 'error', CRITICAL: 'error', MEDIUM: 'warning',
  LOW: 'success', EXPIRED: 'default', CANCELLED: 'default',
};

export function StatusChip({ value }: { value?: string | null }) {
  if (!value) return null;
  return <Chip size="small" label={value.replaceAll('_', ' ')} color={statusColor[value] ?? 'default'} variant="outlined" />;
}

export const fmt = (iso?: string | null) => (iso ? new Date(iso).toLocaleString() : '—');

/** Confirmation dialog with an optional mandatory reason, used for every destructive or audited action. */
export function ConfirmDialog(props: {
  open: boolean;
  title: string;
  message?: ReactNode;
  reasonLabel?: string;
  reasonRequired?: boolean;
  confirmLabel?: string;
  danger?: boolean;
  onClose: () => void;
  onConfirm: (reason: string) => Promise<unknown>;
}) {
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const close = () => {
    setReason('');
    setError(null);
    props.onClose();
  };
  return (
    <Dialog open={props.open} onClose={close} fullWidth maxWidth="sm">
      <DialogTitle>{props.title}</DialogTitle>
      <DialogContent>
        <ErrorAlert error={error} />
        {props.message && <Box sx={{ mb: 2 }}>{props.message}</Box>}
        {props.reasonLabel && (
          <TextField
            autoFocus fullWidth multiline minRows={2} label={props.reasonLabel} value={reason}
            onChange={(e) => setReason(e.target.value)} required={props.reasonRequired}
          />
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={close}>Cancel</Button>
        <Button
          variant="contained"
          color={props.danger ? 'error' : 'primary'}
          disabled={busy || (props.reasonRequired && reason.trim().length === 0)}
          onClick={async () => {
            setBusy(true);
            setError(null);
            try {
              await props.onConfirm(reason.trim());
              close();
            } catch (e) {
              setError(e);
            } finally {
              setBusy(false);
            }
          }}
        >
          {props.confirmLabel ?? 'Confirm'}
        </Button>
      </DialogActions>
    </Dialog>
  );
}
