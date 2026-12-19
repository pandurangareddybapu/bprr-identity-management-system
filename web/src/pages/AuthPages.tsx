import { Alert, Box, Button, Card, CardContent, Stack, TextField, Typography } from '@mui/material';
import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../auth/auth';

export function LoginPage() {
  const start = useAuth((s) => s.start);
  const [slug, setSlug] = useState(localStorage.getItem('bprr.lastTenant') ?? '');
  const [email, setEmail] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      localStorage.setItem('bprr.lastTenant', slug.trim().toLowerCase());
      let idpHint: string | undefined;
      if (email.includes('@') && slug !== 'platform') {
        const base = (import.meta.env.VITE_API_BASE_URL ?? '') + '/api/v1/public';
        const res = await fetch(`${base}/tenants/${encodeURIComponent(slug.trim())}/idp-hint?email=${encodeURIComponent(email)}`);
        if (res.ok) idpHint = ((await res.json()) as { idpHint?: string }).idpHint;
      }
      await start(slug, email || undefined, idpHint);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Sign-in failed');
      setBusy(false);
    }
  };

  return (
    <Box sx={{ minHeight: '100vh', display: 'flex', alignItems: 'center', justifyContent: 'center', bgcolor: 'grey.100', p: 2 }}>
      <Card sx={{ maxWidth: 420, width: '100%' }}>
        <CardContent>
          <Stack component="form" onSubmit={(e) => { e.preventDefault(); void submit(); }} sx={{ gap: 2 }}>
            <Typography variant="h5" component="h1">Sign in to BPRR Identity</Typography>
            {error && <Alert severity="error">{error}</Alert>}
            <TextField label="Organisation" value={slug} onChange={(e) => setSlug(e.target.value)} required
              helperText="Your organisation's identifier, e.g. acme" autoFocus />
            <TextField label="Work email (optional)" type="email" value={email} onChange={(e) => setEmail(e.target.value)}
              helperText="Routes you to your company's single sign-on when configured" />
            <Button type="submit" variant="contained" size="large" disabled={busy || !slug.trim()}>Continue</Button>
            <Typography variant="body2" color="text.secondary">
              Authentication, MFA and passkeys are handled by your organisation's secure sign-in page.
            </Typography>
          </Stack>
        </CardContent>
      </Card>
    </Box>
  );
}

export function CallbackPage() {
  const completeLogin = useAuth((s) => s.completeLogin);
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);
  const once = useRef(false);
  useEffect(() => {
    if (once.current) return;
    once.current = true;
    completeLogin().then(() => navigate('/', { replace: true })).catch((e: unknown) =>
      setError(e instanceof Error ? e.message : 'Sign-in could not be completed'));
  }, [completeLogin, navigate]);
  return (
    <Box sx={{ p: 4, maxWidth: 480, mx: 'auto' }}>
      {error ? (
        <Alert severity="error" action={<Button href="/">Start again</Button>}>{error}</Alert>
      ) : (
        <Typography>Completing sign-in…</Typography>
      )}
    </Box>
  );
}
