import { expect, test } from '@playwright/test';

test('shows the connection failure and retries from the keyboard', async ({ page }) => {
  await page.route('**/api/v1/status', (route) => route.fulfill({ status: 503 }));
  await page.route('**/api/v1/me', (route) => route.fulfill({ status: 401 }));
  await page.goto('/');
  await page.getByText('API connection', { exact: true }).click();
  await expect(page.getByRole('status')).toHaveText('Unavailable');

  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.getByRole('button', { name: 'Check again' }).focus();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('status')).toHaveText('Available');
});
