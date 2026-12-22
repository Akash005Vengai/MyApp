import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import readingTracker from '../../packages/configuration-schemas/examples/reading-tracker.json' with { type: 'json' };

const moduleKey = 'reading_tracker';
const adminEmail = 'phase35-admin@example.test';

async function signIn(page, email, password) {
  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

async function invite(admin, page, email, name) {
  await admin.getByLabel('Recipient email').fill(email);
  await admin.getByRole('button', { name: 'Create invitation' }).click();
  await expect(admin.getByLabel('Recipient email')).toHaveValue('');
  const code = await admin.getByLabel('Invitation code').inputValue();
  const password = 'Fixture-' + randomUUID();
  await page.goto('/app');
  await page.getByRole('button', { name: 'I have an invitation' }).click();
  await page.getByLabel('Invitation code').fill(code);
  await page.getByLabel('Display name').fill(name);
  await page.getByLabel('Password', { exact: true }).fill(password);
  await page.getByRole('button', { name: 'Accept invitation' }).click();
  await expect(page.getByText('Invitation accepted.', { exact: false })).toBeVisible();
  await signIn(page, email, password);
}

async function openModule(studio) {
  await studio.getByLabel('Module key', { exact: true }).fill(moduleKey);
  await studio.getByRole('button', { name: 'Open module or start draft' }).click();
}

async function addField(studio, field) {
  await studio.getByRole('button', { name: 'Add field' }).click();
  await studio.getByLabel('Field ID', { exact: true }).last().fill(field.id);
  await studio.getByLabel('Field label', { exact: true }).last().fill(field.label);
  await studio.getByLabel('Field type', { exact: true }).last().selectOption(field.type);
  if (field.required) await studio.getByRole('checkbox', { name: 'Required', exact: true }).last().check();
  if (field.options) await studio.getByLabel('Options, separated by commas').last().fill(field.options.join(', '));
}

async function applyRelease(releases, version, rollback = false) {
  await releases.getByRole('button', { name: 'Save review' }).click();
  await releases.getByRole('button', { name: rollback ? 'Apply rollback' : 'Apply release', exact: true }).click();
  await expect(releases.getByText(`${moduleKey} · Active version ${version}`, { exact: true })).toBeVisible();
}

test('two invited readers keep private data isolated while an optional field is published', async ({ browser, baseURL, page: admin }) => {
  test.setTimeout(120_000);
  const readerContext = await browser.newContext({ baseURL, viewport: { width: 390, height: 844 } });
  const otherContext = await browser.newContext({ baseURL });
  try {
    const reader = await readerContext.newPage();
    const other = await otherContext.newPage();
    await admin.goto('/admin');
    await signIn(admin, adminEmail, process.env.LIFEOS_LIVE_ADMIN_PASSWORD);
    const asset = await admin.locator('script[type=module][src]').getAttribute('src');
    expect(asset).toMatch(/^\/assets\//);
    await invite(admin, reader, 'phase35-reader@example.test', 'First reader');
    await invite(admin, other, 'phase35-other@example.test', 'Second reader');
    const modules = reader.getByRole('region', { name: 'Modules', exact: true });
    await modules.getByRole('button', { name: 'View modules' }).click();
    await expect(modules.getByText('No modules are available in the picker.')).toBeVisible();

    const studio = admin.getByRole('region', { name: 'Module Studio' });
    await openModule(studio);
    await studio.getByLabel('Module name', { exact: true }).fill('Reading Tracker');
    for (const field of readingTracker.fields) await addField(studio, field);
    await studio.getByLabel('Form field IDs, in order').fill(readingTracker.form.join(', '));
    await studio.getByLabel('Table field IDs, in order').fill(readingTracker.columns.join(', '));
    await studio.getByRole('button', { name: 'Preview module' }).click();
    await expect(studio.getByRole('heading', { name: 'Preview · Reading Tracker' })).toBeVisible();
    await studio.getByRole('button', { name: 'Validate and save draft' }).click();

    const stale = await admin.context().newPage();
    await stale.goto('/admin');
    const staleStudio = stale.getByRole('region', { name: 'Module Studio' });
    await expect(studio.getByText('Draft validated and saved.', { exact: true })).toBeVisible();
    await openModule(staleStudio);
    await expect(staleStudio.getByLabel('Module name', { exact: true })).toHaveValue('Reading Tracker');
    await studio.getByLabel('Navigation label').fill('My library');
    await studio.getByRole('button', { name: 'Validate and save draft' }).click();
    await expect(studio.getByText('Draft validated and saved.', { exact: true })).toBeVisible();
    await staleStudio.getByLabel('Module name', { exact: true }).fill('Stale name');
    await staleStudio.getByRole('button', { name: 'Validate and save draft' }).click();
    await expect(staleStudio.getByRole('alert')).toContainText('The draft changed');
    await stale.close();

    await studio.getByRole('button', { name: 'Submit for review' }).click();
    await expect(studio.getByText('Draft submitted.', { exact: false })).toBeVisible();
    const releases = admin.getByRole('region', { name: 'Releases', exact: true });
    await releases.getByLabel('Release module key').fill(moduleKey);
    await releases.getByRole('button', { name: 'Load releases' }).click();
    await applyRelease(releases, 1);

    await modules.getByRole('button', { name: 'Refresh modules' }).click();
    await modules.getByLabel('Module', { exact: true }).selectOption({ label: 'My library' });
    await modules.getByRole('button', { name: 'New record' }).click();
    await modules.getByLabel('Title', { exact: true }).fill('Dune');
    await modules.getByLabel('Reading status', { exact: true }).selectOption('Reading');
    const created = reader.waitForResponse((response) => response.url().endsWith('/records') && response.request().method() === 'POST');
    await modules.getByRole('button', { name: 'Save record' }).click();
    const record = await (await created).json();
    await expect(modules.getByRole('cell', { name: 'Dune', exact: true })).toBeVisible();
    await modules.getByRole('button', { name: 'Edit', exact: true }).click();
    await modules.getByLabel('Title', { exact: true }).fill('Dune Messiah');
    await modules.getByRole('button', { name: 'Save record' }).click();
    await expect(modules.getByRole('cell', { name: 'Dune Messiah', exact: true })).toBeVisible();

    const readerProfile = await (await reader.request.get('/api/v1/me')).json();
    const otherProfile = await (await other.request.get('/api/v1/me')).json();
    const privateRecords = (profile) => `/api/v1/workspaces/${profile.personalWorkspaceId}/modules/${moduleKey}/records`;
    const denied = await other.request.get(`${privateRecords(readerProfile)}/${record.id}`);
    const missing = await other.request.get(`${privateRecords(otherProfile)}/${randomUUID()}`);
    expect(denied.status()).toBe(404);
    expect(missing.status()).toBe(404);
    expect(await denied.text()).toBe(await missing.text());
    expect(await (await other.request.get(privateRecords(otherProfile))).json()).toEqual([]);
    await modules.getByRole('button', { name: 'Archive', exact: true }).click();
    await modules.getByRole('button', { name: 'Confirm archive' }).click();
    await modules.getByRole('button', { name: 'View archived records' }).click();
    await modules.getByRole('button', { name: 'Restore', exact: true }).click();
    await modules.getByRole('button', { name: 'Confirm restore' }).click();
    await modules.getByRole('button', { name: 'View active records' }).click();
    await expect(modules.getByRole('cell', { name: 'Dune Messiah' })).toBeVisible();

    const requestTitle = 'Add reader notes';
    const feedback = reader.getByRole('region', { name: 'Private feedback' });
    await feedback.getByLabel('Feature request title').fill(requestTitle);
    await feedback.getByLabel('Description').fill('A place for short notes about each book.');
    await feedback.getByRole('button', { name: 'Submit feature request' }).click();
    await expect(feedback.getByText(requestTitle)).toBeVisible();
    await other.getByRole('button', { name: 'View my requests' }).click();
    await expect(other.getByText('No feedback to show.')).toBeVisible();
    const review = admin.getByRole('region', { name: 'Review feedback' });
    await review.getByRole('button', { name: 'View review queue' }).click();
    await review.getByRole('button', { name: 'Start review' }).click();
    await review.getByRole('button', { name: 'Accept', exact: true }).click();
    await expect(review.getByText('Accepted', { exact: true })).toBeVisible();
    await feedback.getByRole('button', { name: 'Refresh feedback' }).click();
    await expect(feedback.getByText('Accepted', { exact: true })).toBeVisible();

    await openModule(studio);
    await expect(studio.getByLabel('Navigation label')).toHaveValue('My library');
    await addField(studio, { id: 'notes', label: 'Reader notes', type: 'TEXT' });
    await studio.getByLabel('Form field IDs, in order').fill([...readingTracker.form, 'notes'].join(', '));
    await studio.getByLabel('Table field IDs, in order').fill([...readingTracker.columns, 'notes'].join(', '));
    await studio.getByRole('button', { name: 'Validate and save draft' }).click();
    await studio.getByRole('button', { name: 'Compare with published version' }).click();
    await expect(studio.getByRole('region', { name: 'Draft comparison' }).getByText('Field · notes')).toBeVisible();
    await studio.getByRole('button', { name: 'Submit for review' }).click();
    await expect(studio.getByText('Draft submitted.', { exact: false })).toBeVisible();
    await releases.getByRole('button', { name: 'Load releases' }).click();
    await applyRelease(releases, 2);

    await releases.getByLabel('Restore a published version').selectOption('1');
    await releases.getByRole('button', { name: 'Submit rollback for review' }).click();
    await applyRelease(releases, 1, true);
    await releases.getByLabel('Restore a published version').selectOption('2');
    await releases.getByRole('button', { name: 'Submit rollback for review' }).click();
    await applyRelease(releases, 2, true);

    await reader.reload();
    expect(await reader.locator('script[type=module][src]').getAttribute('src')).toBe(asset);
    await modules.getByRole('button', { name: 'View modules' }).click();
    await modules.getByLabel('Module', { exact: true }).selectOption(moduleKey);
    await modules.getByRole('button', { name: 'View records' }).click();
    await expect(modules.getByRole('columnheader', { name: 'Reader notes' })).toBeVisible();
    await modules.getByRole('button', { name: 'Edit', exact: true }).click();
    await modules.getByLabel('Reader notes', { exact: true }).fill('An older record still edits');
    await modules.getByRole('button', { name: 'Save record' }).click();
    await expect(modules.getByRole('cell', { name: 'An older record still edits' })).toBeVisible();
    await modules.getByRole('button', { name: 'New record' }).click();
    await modules.getByLabel('Title', { exact: true }).fill('Foundation');
    await modules.getByLabel('Reading status', { exact: true }).selectOption('Planned');
    await modules.getByLabel('Reader notes', { exact: true }).fill('A new record uses the same build');
    await modules.getByRole('button', { name: 'Save record' }).click();
    await expect(modules.getByRole('cell', { name: 'A new record uses the same build' })).toBeVisible();
    const newRow = modules.getByRole('row').filter({ has: reader.getByRole('cell', { name: 'Foundation', exact: true }) });
    await newRow.getByRole('button', { name: 'Edit', exact: true }).click();
    await modules.getByLabel('Reader notes', { exact: true }).fill('A new record also edits');
    await modules.getByRole('button', { name: 'Save record' }).click();
    await expect(newRow.getByRole('cell', { name: 'A new record also edits' })).toBeVisible();

    await openModule(studio);
    await expect(studio.getByRole('heading', { name: moduleKey, exact: true })).toBeVisible();
    await studio.getByText('Import or export configuration', { exact: true }).click();
    const downloaded = admin.waitForEvent('download');
    await studio.getByRole('link', { name: 'Download saved configuration' }).click();
    const configurationFile = await downloaded;
    expect(configurationFile.suggestedFilename()).toBe('reading_tracker.lifeos.json');
    const clone = 'reading_tracker_copy';
    await studio.getByLabel('Module key', { exact: true }).fill(clone);
    await studio.getByRole('button', { name: 'Open module or start draft' }).click();
    await expect(studio.getByRole('heading', { name: clone, exact: true })).toBeVisible();
    await studio.getByText('Import or export configuration', { exact: true }).click();
    await studio.getByLabel('Configuration JSON file').setInputFiles(await configurationFile.path());
    await studio.getByRole('button', { name: 'Load into editor' }).click();
    await expect(studio.getByText('Configuration loaded.', { exact: false })).toBeVisible();
    await expect(studio.getByLabel('Navigation label')).toHaveValue('My library');
    await expect(studio.getByLabel('Field label', { exact: true }).last()).toHaveValue('Reader notes');
    expect((await admin.request.get(`/api/v1/admin/modules/${clone}/draft`)).status()).toBe(404);

    const personalLedger = reader.getByRole('region', { name: 'Personal ledger' });
    await personalLedger.getByRole('button', { name: 'Open ledger' }).click();
    await personalLedger.getByLabel('Account name').fill('Reading cash');
    await personalLedger.getByRole('button', { name: 'Create account' }).click();
    await expect(personalLedger.getByText('Reading cash', { exact: true })).toBeVisible();
    await personalLedger.getByText('Post a transaction', { exact: true }).click();
    await personalLedger.getByLabel('To account').selectOption({ label: 'Reading cash (INR)' });
    await personalLedger.getByLabel('Amount', { exact: true }).fill('42.15');
    await personalLedger.getByRole('button', { name: 'Post transaction' }).click();
    await expect(personalLedger.locator('dd').filter({ hasText: /^INR 42\.15$/ })).toBeVisible();
    const otherLedger = other.getByRole('region', { name: 'Personal ledger' });
    await otherLedger.getByRole('button', { name: 'Open ledger' }).click();
    await expect(otherLedger.getByText('Create an account to start posting transactions.')).toBeVisible();
  } finally {
    await readerContext.close();
    await otherContext.close();
  }
});
