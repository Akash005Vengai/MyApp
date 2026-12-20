import { expect, test } from '@playwright/test';

const ownerId = 'eaa10c6e-965b-4fd4-8c05-58d74820d312';
const readerId = 'fccc2087-fb2b-4732-9085-6e02a2692f1b';

test.beforeEach(async ({ page }) => {
  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.route('**/api/v1/me', (route) => route.fulfill({
    json: { id: ownerId, displayName: 'Owner', personalWorkspaceId: 'home', canInvite: false },
  }));
  await page.route('**/api/v1/auth/csrf', (route) => route.fulfill({
    json: { headerName: 'X-CSRF-TOKEN', token: 'fixture-csrf' },
  }));
});

test('owner creates a workspace, grants access, changes the role and removes the member', async ({ page }) => {
  let role = null;
  await page.route('**/api/v1/workspaces', (route) => {
    if (route.request().method() === 'POST') {
      expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
      expect(route.request().postDataJSON()).toEqual({ name: 'Reading group' });
      return route.fulfill({ status: 201, json: { id: 'shared', name: 'Reading group', kind: 'SHARED' } });
    }
    return route.fulfill({ json: [{ id: 'home', name: 'Personal', kind: 'PERSONAL' }] });
  });
  await page.route('**/api/v1/workspaces/shared/members', (route) => route.fulfill({
    json: [
      { id: ownerId, displayName: 'Owner', owner: true, role: 'WORKSPACE_MANAGER' },
      ...(role ? [{ id: readerId, displayName: 'Reader', owner: false, role }] : []),
    ],
  }));
  await page.route('**/api/v1/workspaces/shared/member-roles', (route) => route.fulfill({
    json: [{ code: 'CUSTOM_CONTRIBUTOR', name: 'Contributor' }],
  }));
  await page.route(`**/api/v1/workspaces/shared/members/${readerId}`, (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    if (route.request().method() === 'PUT') role = route.request().postDataJSON().role;
    else {
      expect(route.request().method()).toBe('DELETE');
      role = null;
    }
    return route.fulfill({ status: 204 });
  });

  await page.goto('/');
  await page.getByRole('button', { name: 'View workspaces' }).click();
  await page.getByLabel('New workspace name').fill('Reading group');
  await page.getByRole('button', { name: 'Create shared workspace' }).click();
  await expect(page.getByLabel('Workspace', { exact: true })).toHaveValue('shared');
  await page.getByRole('button', { name: 'Manage members' }).click();
  await page.getByLabel('Member user ID').fill(readerId);
  await page.getByRole('button', { name: 'Add member' }).click();
  await expect(page.getByText('Reader · Viewer')).toBeVisible();
  await page.getByLabel('Role for Reader').selectOption('CUSTOM_CONTRIBUTOR');
  await page.getByRole('button', { name: 'Save role' }).click();
  await expect(page.getByText('Reader · Contributor')).toBeVisible();
  await page.getByLabel('Role for Reader').selectOption('WORKSPACE_MANAGER');
  await page.getByRole('button', { name: 'Save role' }).click();
  await expect(page.getByText('Reader · Manager')).toBeVisible();
  await page.getByRole('button', { name: 'Remove Reader' }).click();
  await page.getByRole('button', { name: 'Confirm removal' }).click();
  await expect(page.getByText('Member removed.')).toBeVisible();
  await expect(page.getByText('Reader · Manager')).toHaveCount(0);
});

test('viewer cannot see member editing controls', async ({ page }) => {
  await page.route('**/api/v1/workspaces', (route) => route.fulfill({
    json: [{ id: 'shared', name: 'Reading group', kind: 'SHARED' }],
  }));
  await page.route('**/api/v1/workspaces/shared/members', (route) => route.fulfill({ status: 404 }));

  await page.goto('/');
  await page.getByRole('button', { name: 'View workspaces' }).click();
  await page.getByLabel('Workspace', { exact: true }).selectOption('shared');
  await page.getByRole('button', { name: 'Manage members' }).click();
  await expect(page.getByText('Member management is unavailable for this workspace.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Add member' })).toHaveCount(0);
});
