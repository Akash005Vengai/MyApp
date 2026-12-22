import { expect, test } from '@playwright/test';

test('posts a personal ledger transfer and retries with the original request ID', async ({ page }) => {
  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.route('**/api/v1/me', (route) => route.fulfill({ json: {
    id: 'reader', displayName: 'Reader', personalWorkspaceId: 'home', canInvite: false,
  } }));
  await page.route('**/api/v1/auth/csrf', (route) => route.fulfill({ json: { headerName: 'X-CSRF-TOKEN', token: 'fixture' } }));
  const accounts = [];
  const transactions = [];
  const attempts = [];
  await page.route('**/api/v1/finance/ledger', (route) => route.fulfill({ json: { accounts, recentTransactions: transactions } }));
  await page.route('**/api/v1/finance/accounts', (route) => {
    const body = route.request().postDataJSON();
    const account = { id: body.requestId, name: body.name, currency: body.currency, balance: '0.00' };
    accounts.push(account);
    return route.fulfill({ status: 201, json: account });
  });
  await page.route('**/api/v1/finance/transactions', (route) => {
    const body = route.request().postDataJSON();
    attempts.push(body);
    if (attempts.length === 1) {
      transactions.push({ ...body, id: body.requestId, currency: 'INR', postedAt: '2026-12-22T09:00:00Z' });
      accounts[0].balance = '-23.40';
      accounts[1].balance = '23.40';
      return route.fulfill({ status: 503 });
    }
    return route.fulfill({ status: 201, json: transactions[0] });
  });

  await page.goto('/app');
  const ledger = page.getByRole('region', { name: 'Personal ledger' });
  await ledger.getByRole('button', { name: 'Open ledger' }).click();
  await ledger.getByLabel('Account name').fill('Cash');
  await ledger.getByRole('button', { name: 'Create account' }).click();
  await expect(ledger.getByText('Cash', { exact: true })).toBeVisible();
  await ledger.getByText('Add an account', { exact: true }).click();
  await ledger.getByLabel('Account name').fill('Savings');
  await ledger.getByRole('button', { name: 'Create account' }).click();
  await expect(ledger.getByText('Savings', { exact: true })).toBeVisible();

  await ledger.getByText('Post a transaction', { exact: true }).click();
  await ledger.getByLabel('Transaction type').selectOption('TRANSFER');
  await ledger.getByLabel('From account').selectOption({ label: 'Cash (INR)' });
  await ledger.getByLabel('To account').selectOption({ label: 'Savings (INR)' });
  await ledger.getByLabel('Amount', { exact: true }).fill('23.40');
  await ledger.getByLabel('Note (optional)').fill('Savings top-up');
  const post = ledger.getByRole('button', { name: 'Post transaction' });
  await post.focus();
  await page.keyboard.press('Enter');
  await expect(ledger.getByRole('alert')).toContainText('Try again');
  await post.click();
  await expect(ledger.getByRole('status')).toHaveText('Transaction posted.');
  expect(attempts).toEqual([attempts[0], attempts[0]]);
  expect(attempts[0]).toMatchObject({ kind: 'TRANSFER', amount: '23.40', fromAccountId: accounts[0].id, toAccountId: accounts[1].id });
  await expect(ledger.getByText('INR -23.40', { exact: true })).toBeVisible();
  await expect(ledger.getByText('Savings top-up', { exact: true })).toHaveCount(1);
  expect(await ledger.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true);
});
