import { expect, test, type Page } from '@playwright/test';
import { createHmac } from 'node:crypto';

/**
 * Full journey through real Keycloak, OPA, PostgreSQL and the API:
 * platform operator signs in (authorization code + PKCE) and onboards a tenant; the tenant realm is created
 * and the first administrator is invited by email; the administrator signs in and manages identities.
 * Required env: E2E_OPERATOR_USER, E2E_OPERATOR_PASSWORD, E2E_KEYCLOAK_URL, E2E_KEYCLOAK_ADMIN_USER,
 * E2E_KEYCLOAK_ADMIN_PASSWORD (used only to set the invited admin's password instead of reading the email),
 * E2E_MAILDIR (optional: verifies the invitation email was delivered).
 */
const env = (k: string) => {
  const v = process.env[k];
  if (!v) throw new Error(`${k} must be set`);
  return v;
};

/** RFC 6238 TOTP (SHA-1, 6 digits, 30 s) from a base32 secret. */
function totp(secretBase32: string, at = Date.now()): string {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const clean = secretBase32.replace(/[\s=]/g, '').toUpperCase();
  let bits = '';
  for (const c of clean) bits += alphabet.indexOf(c).toString(2).padStart(5, '0');
  const key = Buffer.from(bits.match(/.{8}/g)!.map((b) => parseInt(b, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(at / 30_000)));
  const h = createHmac('sha1', key).update(counter).digest();
  const o = h[h.length - 1]! & 0xf;
  const code = ((h.readUInt32BE(o) & 0x7fffffff) % 1_000_000).toString();
  return code.padStart(6, '0');
}

const otpSecrets = new Map<string, string>();

/** Completes Keycloak MFA: enrols TOTP on first login, otherwise answers the OTP challenge. */
async function completeMfa(page: Page, user: string) {
  await page.waitForLoadState('domcontentloaded');
  if (await page.locator('#mode-manual').isVisible().catch(() => false)) {
    await page.locator('#mode-manual').click();
    const secret = (await page.locator('#kc-totp-secret-key').innerText()).trim();
    otpSecrets.set(user, secret);
    await page.locator('#totp').fill(totp(secret));
    await page.locator('#userLabel').fill('e2e');
    await page.locator('#saveTOTPBtn, input[type=submit]').first().click();
  } else if (await page.locator('#otp').isVisible().catch(() => false)) {
    await page.locator('#otp').fill(totp(otpSecrets.get(user)!));
    await page.locator('#kc-login').click();
  }
}

async function keycloakLogin(page: Page, org: string, user: string, password: string) {
  await page.goto('/');
  await page.getByLabel(/Organisation/).fill(org);
  await page.getByRole('button', { name: 'Continue' }).click();
  await page.waitForURL(/\/realms\/.+\/protocol\/openid-connect\/auth/);
  expect(page.url()).toContain('code_challenge_method=S256');
  await page.locator('#username').fill(user);
  await page.locator('#password').fill(password);
  await page.locator('#kc-login').click();
  await completeMfa(page, user);
}

test('operator onboards a tenant and the tenant administrator manages identities', async ({ page, request }) => {
  const slug = `e2e-${Date.now().toString(36)}`;
  const adminEmail = `admin@${slug}.example`;

  await keycloakLogin(page, 'platform', env('E2E_OPERATOR_USER'), env('E2E_OPERATOR_PASSWORD'));
  await expect(page.getByRole('heading', { name: 'Platform overview' })).toBeVisible();
  await page.getByRole('link', { name: 'Tenants', exact: true }).click();
  await page.getByRole('button', { name: 'Onboard tenant' }).click();
  const onboard = page.getByRole('dialog');
  await onboard.getByLabel('Organisation id (slug)').fill(slug);
  await onboard.getByLabel('Display name').fill(`E2E ${slug}`);
  await onboard.getByLabel('First administrator email').fill(adminEmail);
  await onboard.getByLabel('Administrator given name').fill('Ada');
  await onboard.getByLabel('Administrator family name').fill('Admin');
  await onboard.getByRole('button', { name: 'Onboard' }).click();
  const row = page.getByRole('row').filter({ hasText: slug });
  await expect(row.getByText('ACTIVE')).toBeVisible({ timeout: 60_000 });

  if (process.env.E2E_MAILDIR) {
    const fs = await import('node:fs');
    const path = await import('node:path');
    const dir = path.join(process.env.E2E_MAILDIR, 'new');
    const mails = fs.readdirSync(dir).map((f) => fs.readFileSync(path.join(dir, f), 'utf8'));
    expect(mails.some((m) => m.includes(adminEmail) && m.includes('action-token'))).toBeTruthy();
  }

  // Complete the invitation out of band: set a password through the Keycloak admin API.
  const kc = env('E2E_KEYCLOAK_URL');
  const tokenRes = await request.post(`${kc}/realms/master/protocol/openid-connect/token`, {
    form: { grant_type: 'password', client_id: 'admin-cli', username: env('E2E_KEYCLOAK_ADMIN_USER'), password: env('E2E_KEYCLOAK_ADMIN_PASSWORD') },
  });
  const adminToken = (await tokenRes.json()).access_token as string;
  const headers = { Authorization: `Bearer ${adminToken}` };
  const users = await (await request.get(`${kc}/admin/realms/t-${slug}/users?username=${encodeURIComponent(adminEmail)}&exact=true`, { headers })).json();
  const uid = users[0].id as string;
  const password = `E2e-${Math.random().toString(36).slice(2)}-Pw!9`;
  await request.put(`${kc}/admin/realms/t-${slug}/users/${uid}/reset-password`, { headers, data: { type: 'password', value: password, temporary: false } });
  await request.put(`${kc}/admin/realms/t-${slug}/users/${uid}`, { headers, data: { requiredActions: [], emailVerified: true } });

  await page.getByRole('button', { name: 'Platform operator' }).click();
  await page.getByRole('menuitem', { name: 'Sign out' }).click();
  await page.waitForURL(/localhost:5173\/?$/);

  await keycloakLogin(page, slug, adminEmail, password);
  await expect(page.getByRole('heading', { name: /Welcome, Ada Admin/ })).toBeVisible();
  await expect(page.getByText('Active identities')).toBeVisible();

  await page.getByRole('link', { name: 'Identities', exact: true }).click();
  await page.getByRole('button', { name: 'New identity' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Username').fill('grace.hopper');
  await dialog.getByLabel('Given name').fill('Grace');
  await dialog.getByLabel('Family name').fill('Hopper');
  await dialog.getByLabel('Email').fill(`grace@${slug}.example`);
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('heading', { name: 'Grace Hopper' })).toBeVisible();
  await page.getByRole('button', { name: 'activate' }).click();
  await page.getByRole('dialog').getByLabel(/Reason/).fill('Joined the team');
  await page.getByRole('dialog').getByRole('button', { name: 'Confirm' }).click();
  await expect(page.getByText('ACTIVE').first()).toBeVisible();

  await page.getByRole('link', { name: 'Audit log', exact: true }).click();
  await page.getByRole('button', { name: 'Verify integrity' }).click();
  await expect(page.getByText(/Audit chain intact/)).toBeVisible();
  await page.screenshot({ path: 'test-results/audit.png', fullPage: true });
});
