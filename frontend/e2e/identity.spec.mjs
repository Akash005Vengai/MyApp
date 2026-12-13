import { expect, test } from '@playwright/test';

const inviteCode = 'A'.repeat(43);

test.beforeEach(async ({ page }) => {
  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.route('**/api/v1/auth/csrf', (route) => route.fulfill({
    json: { headerName: 'X-CSRF-TOKEN', token: 'fixture-csrf' },
  }));
});

test('signs in, issues an invitation and signs out', async ({ page }) => {
  let session = false;
  await page.route('**/api/v1/me', (route) => route.fulfill(session
    ? { json: { id: 'admin', displayName: 'Super Admin', personalWorkspaceId: 'personal', canInvite: true } }
    : { status: 401 }));
  await page.route('**/api/v1/auth/login', async (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    expect(new URLSearchParams(route.request().postData()).get('email')).toBe('admin@example.test');
    session = true;
    await route.fulfill({ status: 204 });
  });
  await page.route('**/api/v1/admin/invitations', async (route) => {
    expect(route.request().postDataJSON()).toEqual({ email: 'reader@example.test' });
    await route.fulfill({ status: 201, json: { token: inviteCode, expiresAt: '2026-12-13T00:00:00Z' } });
  });
  await page.route('**/api/v1/auth/logout', async (route) => {
    session = false;
    await route.fulfill({ status: 204 });
  });

  await page.goto('/admin');
  await page.getByLabel('Email address').fill('admin@example.test');
  await page.getByLabel('Password', { exact: true }).fill('fixture-admin-password');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Super Admin' })).toBeVisible();

  await page.getByLabel('Recipient email').fill('reader@example.test');
  await page.getByRole('button', { name: 'Create invitation' }).click();
  await expect(page.getByLabel('Invitation code')).toHaveValue(inviteCode);

  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await expect(page.getByLabel('Invitation code')).toHaveCount(0);
});

test('accepts an invitation and shows login errors accessibly', async ({ page }) => {
  await page.route('**/api/v1/me', (route) => route.fulfill({ status: 401 }));
  await page.route('**/api/v1/auth/invitations/redeem', async (route) => {
    expect(route.request().postDataJSON()).toEqual({
      token: inviteCode, displayName: 'Reader', password: 'fixture-reader-password',
    });
    await route.fulfill({ status: 201 });
  });
  await page.route('**/api/v1/auth/login', (route) => route.fulfill({ status: 401 }));

  await page.goto('/');
  await page.getByRole('button', { name: 'I have an invitation' }).click();
  await page.getByLabel('Invitation code').fill(inviteCode);
  await page.getByLabel('Display name').fill('Reader');
  await page.getByLabel('Password', { exact: true }).fill('fixture-reader-password');
  await page.getByRole('button', { name: 'Accept invitation' }).click();
  await expect(page.getByText('Invitation accepted.', { exact: false })).toBeVisible();
  await page.getByLabel('Email address').fill('reader@example.test');
  await page.getByLabel('Password', { exact: true }).fill('incorrect-password');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText('Email or password is incorrect.');
});

test('lists sessions and lets the user end another session', async ({ page }) => {
  const now = '2026-12-12T09:00:00Z';
  await page.route('**/api/v1/me', (route) => route.fulfill({
    json: { id: 'reader', displayName: 'Reader', personalWorkspaceId: 'personal', canInvite: false },
  }));
  await page.route('**/api/v1/me/sessions', (route) => route.fulfill({
    json: [
      { id: 'here', createdAt: now, lastAccessAt: now, expiresAt: now, current: true },
      { id: 'other', createdAt: now, lastAccessAt: now, expiresAt: now, current: false },
    ],
  }));
  await page.route('**/api/v1/me/sessions/other', (route) => {
    expect(route.request().method()).toBe('DELETE');
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    return route.fulfill({ status: 204 });
  });

  await page.goto('/');
  await page.getByRole('button', { name: 'View sessions' }).click();
  await expect(page.getByText('Current session', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'End session' }).click();
  await expect(page.getByText('Session ended.')).toBeVisible();
  await expect(page.getByText('Other session', { exact: true })).toHaveCount(0);
});

test('redeems a reset code and returns to sign in', async ({ page }) => {
  await page.route('**/api/v1/me', (route) => route.fulfill({ status: 401 }));
  await page.route('**/api/v1/auth/password/reset', (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    expect(route.request().postDataJSON()).toEqual({ token: inviteCode, password: 'fixture-new-password' });
    return route.fulfill({ status: 204 });
  });

  await page.goto('/');
  await page.getByRole('button', { name: 'I have a reset code' }).click();
  await page.getByLabel('Reset code').fill(inviteCode);
  await page.getByLabel('Password', { exact: true }).fill('fixture-new-password');
  await page.getByRole('button', { name: 'Reset password' }).click();
  await expect(page.getByText('Password updated. Sign in with your new password.')).toBeVisible();
});
