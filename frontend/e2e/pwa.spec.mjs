import { expect, test } from '@playwright/test';

test('the installed portal fallback caches only the public offline page', async ({ page, context, request }) => {
  const response = await request.get('/manifest.webmanifest');
  expect(response.ok()).toBe(true);
  const manifest = await response.json();
  expect(manifest.start_url).toBe('/app');
  expect(manifest.display).toBe('standalone');
  for (const size of [192, 512]) {
    const icon = manifest.icons.find((item) => item.sizes === `${size}x${size}`);
    const bytes = await (await request.get(icon.src)).body();
    expect(bytes.readUInt32BE(16)).toBe(size);
    expect(bytes.readUInt32BE(20)).toBe(size);
  }

  const identity = '**/api/v1/me';
  await page.route(identity, (route) => route.fulfill({ json: {
    id: 'pwa-user', displayName: 'Private fixture', personalWorkspaceId: 'home', canInvite: false,
  } }));
  await page.goto('/app');
  await expect(page.getByRole('heading', { name: 'Private fixture' })).toBeVisible();
  await expect.poll(() => page.evaluate(() => Boolean(navigator.serviceWorker.controller))).toBe(true);
  expect(await page.evaluate(async () => {
    const cache = await caches.open('lifeos-public-v1');
    return (await cache.keys()).map((entry) => new URL(entry.url).pathname).sort();
  })).toEqual(['/offline.css', '/offline.html']);

  await page.unroute(identity);
  await context.setOffline(true);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'LifeOS is offline' })).toBeVisible();
  expect(await page.evaluate(() => fetch('/api/v1/me').then(() => true, () => false))).toBe(false);
});
