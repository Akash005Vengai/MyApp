import { expect, test } from '@playwright/test';

const admin = {
  id: 'admin', email: 'admin@example.test', displayName: 'Administrator', status: 'ACTIVE',
  globalRoles: ['SUPER_ADMIN'],
};
const reader = {
  id: 'reader', email: 'reader@example.test', displayName: 'Reader', status: 'ACTIVE', globalRoles: [],
};

async function mockAccountPage(page, permissions) {
  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.route('**/api/v1/me', (route) => route.fulfill({
    json: { ...permissions, id: admin.id, displayName: admin.displayName, personalWorkspaceId: 'home', canInvite: false },
  }));
  await page.route('**/api/v1/auth/csrf', (route) => route.fulfill({
    json: { headerName: 'X-CSRF-TOKEN', token: 'fixture-csrf' },
  }));
  await page.route('**/api/v1/admin/roles', (route) => route.fulfill({
    json: { roles: [], globalPermissions: ['user.invite', 'user.manage'], workspacePermissions: ['workspace.read'] },
  }));
}

test('admin can confirm status and role changes for another account', async ({ page }) => {
  let current = { ...reader };
  await mockAccountPage(page, { canManageUsers: true, canManageRoles: true });
  await page.route('**/api/v1/admin/users?limit=20', (route) => route.fulfill({ json: [admin, current] }));
  await page.route('**/api/v1/admin/users/reader/status', (route) => {
    expect(route.request().method()).toBe('PUT');
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    current = { ...current, status: route.request().postDataJSON().status };
    return route.fulfill({ status: 204 });
  });
  await page.route('**/api/v1/admin/users/reader/global-roles/USER_MANAGEMENT_ADMIN', (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    current = { ...current, globalRoles: route.request().method() === 'PUT' ? ['USER_MANAGEMENT_ADMIN'] : [] };
    return route.fulfill({ status: 204 });
  });

  await page.goto('/admin');
  await page.getByRole('button', { name: 'View accounts' }).click();
  const ownCard = page.getByRole('listitem').filter({ hasText: admin.email });
  const readerCard = page.getByRole('listitem').filter({ hasText: reader.email });
  await expect(ownCard).toBeVisible();
  await expect(ownCard.getByRole('button')).toHaveCount(0);

  for (const action of ['Disable account', 'Activate account', 'Grant User Management Admin', 'Revoke User Management Admin']) {
    await readerCard.getByRole('button', { name: action, exact: true }).click();
    await page.getByRole('button', { name: 'Confirm change' }).click();
    await expect(page.getByText('Account updated. Existing sessions for this user have ended.')).toBeVisible();
  }
  await expect(readerCard.getByRole('button', { name: 'Grant User Management Admin' })).toBeVisible();
});

test('account managers cannot see role or privileged-account controls', async ({ page }) => {
  await mockAccountPage(page, { canManageUsers: true, canManageRoles: false });
  await page.route('**/api/v1/admin/users?limit=20', (route) => route.fulfill({
    json: [{ ...admin, id: 'other-admin' }, reader],
  }));
  await page.goto('/admin');
  await page.getByRole('button', { name: 'View accounts' }).click();
  await expect(page.getByText(admin.email)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Disable account' })).toHaveCount(1);
  await expect(page.getByRole('button', { name: /^(Grant|Revoke) / })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Manage roles' })).toHaveCount(0);
});

test('admin creates a global role, edits its permissions and grants it to another account', async ({ page }) => {
  let role = null;
  let current = { ...reader };
  await mockAccountPage(page, { canManageUsers: true, canManageRoles: true });
  await page.route('**/api/v1/admin/roles', (route) => {
    if (route.request().method() === 'POST') {
      expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
      expect(route.request().postDataJSON()).toEqual({
        code: 'CUSTOM_INVITER', name: 'Inviter', scope: 'GLOBAL', permissions: ['user.invite'],
      });
      role = { id: 'role-id', revision: 0, ...route.request().postDataJSON() };
      return route.fulfill({ status: 201, json: role });
    }
    return route.fulfill({
      json: { roles: role ? [role] : [], globalPermissions: ['user.invite', 'user.manage'], workspacePermissions: [] },
    });
  });
  await page.route('**/api/v1/admin/roles/role-id', (route) => {
    expect(route.request().method()).toBe('PUT');
    expect(route.request().postDataJSON()).toEqual({ name: 'Inviter', permissions: ['user.manage'], revision: 0 });
    role = { ...role, permissions: ['user.manage'], revision: 1 };
    return route.fulfill({ json: role });
  });
  await page.route('**/api/v1/admin/users?limit=20', (route) => route.fulfill({ json: [admin, current] }));
  await page.route('**/api/v1/admin/users/reader/global-roles/CUSTOM_INVITER', (route) => {
    expect(route.request().method()).toBe('PUT');
    current = { ...current, globalRoles: [role.code] };
    return route.fulfill({ status: 204 });
  });

  await page.goto('/admin');
  await page.getByRole('button', { name: 'Manage roles' }).click();
  await page.getByLabel('Role code').fill('CUSTOM_INVITER');
  await page.getByLabel('Role name').fill('Inviter');
  await page.getByLabel('Invite users').check();
  await page.getByRole('button', { name: 'Create role' }).click();
  await expect(page.getByLabel('Role to edit')).toHaveValue('role-id');
  await page.getByLabel('Invite users').uncheck();
  await page.getByLabel('Manage ordinary accounts').check();
  await page.getByRole('button', { name: 'Save role changes' }).click();
  await expect(page.getByText('Custom role saved.')).toBeVisible();
  await page.getByRole('button', { name: 'View accounts' }).click();
  await page.getByRole('button', { name: 'Grant Inviter (CUSTOM_INVITER)' }).click();
  await page.getByRole('button', { name: 'Confirm change' }).click();
  await expect(page.getByRole('button', { name: 'Revoke Inviter (CUSTOM_INVITER)' })).toBeVisible();
});

test('ordinary users have no account administration panel', async ({ page }) => {
  await mockAccountPage(page, { canManageUsers: false, canManageRoles: false });
  await page.goto('/admin');
  await expect(page.getByRole('heading', { name: admin.displayName })).toBeVisible();
  await expect(page.getByRole('alert')).toHaveText('Your account cannot access Admin Studio.');
  await expect(page.getByRole('heading', { name: 'Accounts' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Admin Studio' })).toHaveCount(0);
  await page.getByRole('link', { name: 'User portal' }).click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(page.getByRole('heading', { name: 'Modules' })).toBeVisible();
});
