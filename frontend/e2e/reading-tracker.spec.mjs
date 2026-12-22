import { expect, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import readingTracker from '../../packages/configuration-schemas/examples/reading-tracker.json' with { type: 'json' };

const profile = { id: 'reader', displayName: 'Reader', personalWorkspaceId: 'home', canInvite: false };
const modules = '/api/v1/workspaces/home/modules';

async function setup(page, extra = {}) {
  await page.route('**/api/v1/status', (route) => route.fulfill({ json: { status: 'available' } }));
  await page.route('**/api/v1/me', (route) => route.fulfill({ json: { ...profile, ...extra } }));
  await page.route('**/api/v1/auth/csrf', (route) => route.fulfill({
    json: { headerName: 'X-CSRF-TOKEN', token: 'fixture-csrf' },
  }));
}

test('Module Studio downloads and loads configuration without saving or publishing it', async ({ page }) => {
  await setup(page, { canConfigureModules: true });
  const key = 'reading_tracker';
  const path = '/api/v1/admin/modules/' + key;
  const draft = { id: 'tracker', key, version: 2, revision: 3, definition: readingTracker };
  const file = { formatVersion: 1, moduleKey: key, definition: readingTracker };
  const imported = { ...readingTracker, name: 'Book library', fields: readingTracker.fields.map((field) =>
    field.id === 'status' ? { ...field, options: ['Reading', 'Finished', 'On hold'] } : field) };
  const writes = [];
  await page.route('**' + path + '/draft', (route) => {
    if (route.request().method() === 'GET') return route.fulfill({ json: draft });
    writes.push(route.request().postDataJSON());
    return route.fulfill({ json: { ...draft, revision: 4, definition: imported } });
  });
  await page.route('**' + path + '/configuration', (route) => route.fulfill({
    json: file, headers: { 'Content-Disposition': 'attachment; filename="reading_tracker.lifeos.json"' },
  }));
  await page.route('**' + path + '/configuration/import-preview', (route) => {
    const request = route.request();
    expect(request.headers()['x-csrf-token']).toBe('fixture-csrf');
    if (request.postData() === '{') return route.fulfill({ status: 422, contentType: 'application/problem+json',
      json: { detail: 'Choose a valid LifeOS configuration JSON file' } });
    expect(request.postDataJSON()).toEqual({ ...file, definition: imported });
    return route.fulfill({ json: imported });
  });

  await page.goto('/admin');
  const studio = page.getByRole('region', { name: 'Module Studio' });
  await studio.getByLabel('Module key', { exact: true }).fill(key);
  await studio.getByRole('button', { name: 'Open module or start draft' }).click();
  await studio.getByText('Import or export configuration').click();
  const downloaded = page.waitForEvent('download');
  await studio.getByRole('link', { name: 'Download saved configuration' }).click();
  const download = await downloaded;
  expect(download.suggestedFilename()).toBe('reading_tracker.lifeos.json');
  expect(JSON.parse(await readFile(await download.path(), 'utf8'))).toEqual(file);

  const input = studio.getByLabel('Configuration JSON file');
  const load = studio.getByRole('button', { name: 'Load into editor' });
  await input.setInputFiles({ name: 'broken.json', mimeType: 'application/json', buffer: Buffer.from('{') });
  await load.focus();
  await page.keyboard.press('Enter');
  await expect(studio.getByRole('alert')).toContainText('Choose a valid LifeOS configuration JSON file');
  await expect(studio.getByLabel('Module name')).toHaveValue('Reading Tracker');
  await input.setInputFiles({ name: 'library.lifeos.json', mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify({ ...file, definition: imported })) });
  await load.click();
  await expect(studio.getByText('Configuration loaded.', { exact: false })).toBeVisible();
  await expect(studio.getByLabel('Module name')).toHaveValue('Book library');
  await expect(studio.getByLabel('Options, separated by commas')).toHaveValue('Reading, Finished, On hold');
  await expect(studio.getByRole('button', { name: 'Submit for review' })).toHaveCount(0);
  expect(writes).toEqual([]);
  await studio.getByRole('button', { name: 'Validate and save draft' }).click();
  await expect(studio.getByText('Draft validated and saved.')).toBeVisible();
  expect(writes).toEqual([{ version: 2, revision: 3, definition: imported }]);
});

test('Module Studio compares a saved revision with the active definition', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await setup(page, { canConfigureModules: true });
  const key = 'reading_tracker';
  const path = '/api/v1/admin/modules/' + key + '/draft';
  const definition = {
    ...readingTracker,
    fields: readingTracker.fields.map((field) => field.id === 'title' ? { ...field, label: 'Book title' } : field),
    columns: [...readingTracker.columns].reverse(),
    dependencies: [{ moduleKey: 'reading_notes', fieldId: 'title', type: 'TEXT' }],
    relationships: [{ key: 'notes', label: 'Notes', targetModule: 'reading_notes', cardinality: 'ONE_TO_MANY' }],
  };
  const draft = { id: 'tracker', key, version: 4, revision: 2, definition };
  const published = { ...draft, version: 1, revision: 0, definition: readingTracker };
  let pair = { draft, published };
  await page.route('**' + path, (route) => route.fulfill({ json: draft }));
  await page.route('**' + path + '/comparison', (route) => route.fulfill({ json: pair }));

  await page.goto('/admin');
  const studio = page.getByRole('region', { name: 'Module Studio' });
  const compare = studio.getByRole('button', { name: 'Compare with published version' });
  const comparison = studio.getByRole('region', { name: 'Draft comparison' });
  await studio.getByLabel('Module key').fill(key);
  await studio.getByRole('button', { name: 'Open module or start draft' }).click();
  await compare.click();
  await expect(comparison.getByText('Published version 1 and draft version 4, revision 2')).toBeVisible();
  await expect(comparison.getByText('Book title', { exact: true })).toBeVisible();
  await expect(comparison.getByText('Title', { exact: true })).toBeVisible();
  await expect(comparison.getByText('Table column order')).toBeVisible();
  await expect(comparison.getByText('Dependency · reading_notes.title')).toBeVisible();
  await expect(comparison.getByText('Relationship · notes')).toBeVisible();
  await expect(comparison.getByText('Form field order')).toHaveCount(0);
  expect(await comparison.evaluate((region) => region.scrollWidth <= region.clientWidth)).toBe(true);

  pair = { draft, published: { ...published, definition } };
  await compare.click();
  await expect(comparison.getByText('No configuration changes.')).toBeVisible();
  pair = { draft, published: null };
  await compare.click();
  await expect(comparison.getByText('This module has no published version yet.')).toBeVisible();
  pair = { draft: { ...draft, revision: 3 }, published };
  await compare.click();
  await expect(studio.getByRole('alert')).toContainText('Open the module again');
  await expect(comparison).toHaveCount(0);

  pair = { draft, published };
  await compare.click();
  await expect(comparison).toBeVisible();
  await studio.getByLabel('Module name').fill('Updated tracker');
  await expect(compare).toHaveCount(0);
  await expect(comparison).toHaveCount(0);
});

test('Reading Tracker preview saves only the template and submits the saved draft for independent review', async ({ page }) => {
  await setup(page, { canConfigureModules: true });
  const writes = [];
  const path = '/api/v1/admin/modules/reading_tracker';
  await page.route('**' + path + '/**', (route) => {
    const request = route.request();
    if (request.method() === 'GET') return route.fulfill({ status: 404 });
    writes.push([request.method(), new URL(request.url()).pathname, request.postDataJSON()]);
    if (request.method() === 'PUT') {
      return route.fulfill({ json: { id: 'tracker', key: 'reading_tracker', version: 1, revision: 0, definition: readingTracker } });
    }
    return route.fulfill({ status: 201, json: { state: 'IN_REVIEW' } });
  });
  await page.goto('/admin');
  const studio = page.getByRole('region', { name: 'Module Studio' });
  await studio.getByRole('button', { name: 'Preview Reading Tracker' }).click();
  await studio.getByLabel('Title', { exact: true }).fill('Sample book');
  await studio.getByLabel('Reading status').selectOption('Reading');
  await studio.getByRole('button', { name: 'Preview table row' }).click();
  await expect(studio.getByRole('cell', { name: 'Sample book' })).toBeVisible();
  expect(writes).toEqual([]);
  await studio.getByRole('button', { name: 'Save as draft' }).click();
  await expect(studio.getByText(/independent reviewer/)).toBeVisible();
  await studio.getByRole('button', { name: 'Submit for review' }).click();
  await expect(studio.getByText(/Ask your reviewer/)).toBeVisible();
  expect(writes).toEqual([
    ['PUT', path + '/draft', { definition: readingTracker }],
    ['POST', path + '/releases', { kind: 'PUBLISH', version: 1, revision: 0 }],
  ]);
});

test('Reading Tracker starter protects existing modules and fails closed on lookup errors', async ({ page }) => {
  await setup(page, { canConfigureModules: true });
  const loader = '**/api/v1/admin/modules/reading_tracker/releases';
  await page.route(loader, (route) => route.fulfill({ status: 503 }));
  await page.goto('/admin');
  const preview = page.getByRole('button', { name: 'Preview Reading Tracker' });
  await preview.click();
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Save as draft' })).toHaveCount(0);
  await page.route(loader, (route) => route.fulfill({ json: { activeVersion: null, releases: [] } }));
  await preview.click();
  await expect(page.getByText(/Reading Tracker already exists/)).toBeVisible();
  await expect(page.getByLabel('Module key', { exact: true })).toHaveValue('reading_tracker');
  await expect(page.getByRole('button', { name: 'Save as draft' })).toHaveCount(0);
});

test('a narrow-screen template preview can be cancelled and a conflicting save never submits', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 });
  await setup(page, { canConfigureModules: true });
  const writes = [];
  await page.route('**/api/v1/admin/modules/reading_tracker/**', (route) => {
    if (route.request().method() === 'GET') return route.fulfill({ status: 404 });
    writes.push(route.request().method());
    return route.fulfill({ status: 409 });
  });
  await page.goto('/admin');
  const studio = page.getByRole('region', { name: 'Module Studio' });
  const preview = studio.getByRole('button', { name: 'Preview Reading Tracker' });
  await preview.press('Enter');
  await studio.getByLabel('Title', { exact: true }).fill('Temporary');
  expect(await studio.evaluate((element) => element.getBoundingClientRect().right)).toBeLessThanOrEqual(320);
  await studio.getByRole('button', { name: 'Cancel' }).click();
  expect(writes).toEqual([]);
  await preview.click();
  await expect(studio.getByLabel('Title', { exact: true })).toHaveValue('');
  await studio.getByRole('button', { name: 'Save as draft' }).click();
  await expect(studio.getByRole('alert')).toContainText('draft changed');
  await expect(studio.getByRole('button', { name: 'Submit for review' })).toHaveCount(0);
  expect(writes).toEqual(['PUT']);
});

test('admin configures and previews a module and the user form follows the published definition', async ({ page }) => {
  await setup(page, { canConfigureModules: true, canPublishModules: true, canApproveReleases: true });
  let draft;
  let published;
  let release;
  let record;
  await page.route('**' + modules, (route) => route.fulfill({ json: published ? [published] : [] }));
  await page.route('**/api/v1/admin/modules/reading_tracker/draft', (route) => {
    if (route.request().method() === 'GET') return route.fulfill({ status: 404 });
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    draft = { id: 'module', key: 'reading_tracker', version: 1, revision: 0,
      definition: route.request().postDataJSON().definition };
    expect(draft.definition.dependencies).toEqual([{ moduleKey: 'reading_notes', fieldId: 'title', type: 'TEXT' }]);
    return route.fulfill({ json: draft });
  });
  const releasePath = '/api/v1/admin/modules/reading_tracker/releases';
  await page.route('**' + releasePath, (route) => {
    if (route.request().method() === 'POST') {
      expect(route.request().postDataJSON()).toEqual({ kind: 'PUBLISH', version: 1, revision: 0 });
      release = { id: 'release', kind: 'PUBLISH', state: 'IN_REVIEW', targetVersion: 1,
        targetRevision: 0, definition: draft.definition };
      return route.fulfill({ status: 201, json: release });
    }
    return route.fulfill({ json: {
      activeVersion: published?.version ?? null,
      publishedVersions: published ? [{ version: 1, revision: 0 }] : [],
      releases: release ? [release] : [],
    } });
  });
  await page.route('**' + releasePath + '/release/review', (route) => {
    expect(route.request().postDataJSON()).toEqual({ decision: 'APPROVED', comment: 'Layout checked' });
    release = { ...release, state: 'APPROVED', reviewComment: 'Layout checked' };
    return route.fulfill({ json: release });
  });
  await page.route('**' + releasePath + '/release/apply', (route) => {
    expect(release.state).toBe('APPROVED');
    published = draft;
    release = { ...release, state: 'PUBLISHED' };
    return route.fulfill({ json: release });
  });
  const records = modules + '/reading_tracker/records';
  let archived = false;
  await page.route('**' + records, (route) => {
    record = { id: 'book', schemaVersion: 1, revision: 0, data: route.request().postDataJSON().data };
    expect(record.data).toEqual({ title: 'Dune', finished_on: '2026-12-13', pages: 412, status: 'Finished' });
    return route.fulfill({ status: 201, json: record });
  });
  await page.route('**' + records + '/book', (route) => {
    const { revision, data } = route.request().postDataJSON();
    expect(revision).toBe(0);
    record = { ...record, revision: 1, data };
    return route.fulfill({ json: record });
  });
  await page.route('**' + records + '/book/archive', (route) => {
    expect(route.request().postDataJSON()).toEqual({ revision: 1 });
    archived = true;
    record = { ...record, revision: 2 };
    return route.fulfill({ status: 204 });
  });
  await page.route('**' + records + '?limit=20&archived=true', (route) =>
    route.fulfill({ json: archived ? [record] : [] }));
  await page.route('**' + records + '?limit=20', (route) =>
    route.fulfill({ json: !archived && record ? [record] : [] }));
  await page.route('**' + records + '/book/restore', (route) => {
    expect(route.request().postDataJSON()).toEqual({ revision: 2 });
    archived = false;
    record = { ...record, revision: 3 };
    return route.fulfill({ json: record });
  });

  await page.goto('/admin');
  await page.getByLabel('Module key', { exact: true }).fill('reading_tracker');
  await page.getByRole('button', { name: 'Open module or start draft' }).click();
  await page.getByLabel('Module name').fill('Reading Tracker');
  for (const [index, id, label, type] of [
    [1, 'title', 'Title', 'TEXT'], [2, 'finished_on', 'Date finished', 'DATE'],
    [3, 'pages', 'Pages', 'INTEGER'], [4, 'status', 'Reading status', 'SINGLE_SELECT'],
  ]) {
    await page.getByRole('button', { name: 'Add field' }).click();
    const field = page.getByRole('group', { name: 'Field ' + index });
    await field.getByLabel('Field ID').fill(id);
    await field.getByLabel('Field label').fill(label);
    await field.getByLabel('Field type').selectOption(type);
    if (type === 'SINGLE_SELECT') await field.getByLabel('Options, separated by commas').fill('Reading, Finished');
  }
  await page.getByLabel('Form field IDs, in order').fill('title, finished_on, pages, status');
  await page.getByLabel('Table field IDs, in order').fill('title, status');
  await page.getByRole('button', { name: 'Add module dependency' }).click();
  await page.getByLabel('Target module key').fill('reading_notes');
  await page.getByLabel('Target field ID').fill('title');
  await page.getByLabel('Required field type').selectOption('TEXT');
  await page.getByRole('button', { name: 'Preview module' }).click();
  await expect(page.getByRole('heading', { name: 'Preview · Reading Tracker' })).toBeVisible();
  await page.getByRole('button', { name: 'Validate and save draft' }).click();
  await page.getByRole('button', { name: 'Submit for review' }).click();
  await expect(page.getByText('Draft submitted.', { exact: false })).toBeVisible();
  await page.getByLabel('Release module key').fill('reading_tracker');
  await page.getByRole('button', { name: 'Load releases' }).click();
  await expect(page.getByRole('button', { name: 'Apply release' })).toHaveCount(0);
  await page.getByLabel('Review comment').fill('Layout checked');
  await page.getByRole('button', { name: 'Save review' }).click();
  await page.getByRole('button', { name: 'Apply release' }).click();
  await expect(page.getByText('Release published.', { exact: true })).toBeVisible();

  await expect(page.getByRole('region', { name: 'Modules', exact: true })).toHaveCount(0);
  await page.getByRole('link', { name: 'User portal' }).click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(page.getByRole('region', { name: 'Module Studio' })).toHaveCount(0);
  await page.getByRole('button', { name: 'View modules' }).click();
  await page.getByLabel('Module', { exact: true }).selectOption('reading_tracker');
  await page.getByRole('button', { name: 'New record' }).click();
  const user = page.getByRole('region', { name: 'Modules', exact: true });
  await user.getByLabel('Title', { exact: true }).fill('Dune');
  await user.getByLabel('Date finished').fill('2026-12-13');
  await user.getByLabel('Pages').fill('412');
  await user.getByLabel('Reading status').selectOption('Finished');
  await user.getByRole('button', { name: 'Save record' }).click();
  await expect(user.getByRole('cell', { name: 'Dune' })).toBeVisible();
  await user.getByRole('button', { name: 'Edit', exact: true }).click();
  await user.getByLabel('Title', { exact: true }).fill('Dune Messiah');
  await user.getByRole('button', { name: 'Save record' }).click();
  await expect(user.getByRole('cell', { name: 'Dune Messiah' })).toBeVisible();
  await user.getByRole('button', { name: 'Archive', exact: true }).click();
  await user.getByRole('button', { name: 'Confirm archive' }).click();
  await expect(user.getByText('Record archived.')).toBeVisible();
  await user.getByRole('button', { name: 'View archived records' }).click();
  await expect(user.getByRole('cell', { name: 'Dune Messiah' })).toBeVisible();
  await expect(user.getByRole('button', { name: 'Edit', exact: true })).toHaveCount(0);
  await user.getByRole('button', { name: 'Restore', exact: true }).click();
  await user.getByRole('button', { name: 'Confirm restore' }).click();
  await expect(user.getByText('Record restored.')).toBeVisible();
  await expect(user.getByText('No archived records.')).toBeVisible();
  await user.getByRole('button', { name: 'View active records' }).click();
  await expect(user.getByRole('cell', { name: 'Dune Messiah' })).toBeVisible();
});

test('searches records by keyboard and keeps the search across pages and archive views', async ({ page }) => {
  await setup(page);
  const path = modules + '/reading_tracker/records';
  const book = (id, title) => ({ id, schemaVersion: 1, revision: 0, data: { title, status: 'Reading' } });
  const active = Array.from({ length: 21 }, (_, index) => book('book-' + index, `Dune % ${index + 1}`));
  active.push(book('other', 'Foundation'));
  const archived = [book('archived', 'Dune % archived')];
  await page.route('**' + modules, (route) => route.fulfill({ json: [
    { id: 'first', key: 'a_other', version: 1, revision: 0, definition: { ...readingTracker, name: 'Other' } },
    { id: 'tracker', key: 'reading_tracker', version: 1, revision: 0,
      definition: { ...readingTracker, navigation: { label: 'Library', order: 10 } } },
    { id: 'hidden', key: 'hidden', version: 1, revision: 0, definition: { ...readingTracker, navigation: { hidden: true } } },
  ] }));
  await page.route('**' + path + '?*', (route) => {
    const params = new URL(route.request().url()).searchParams;
    const source = params.get('archived') ? archived : active;
    const query = (params.get('q') ?? '').toLowerCase();
    const after = source.findIndex((entry) => entry.id === params.get('after'));
    const field = params.get('field');
    const matched = source.slice(after + 1).filter((entry) => entry.data.title.toLowerCase().includes(query)
      && (!field || entry.data[field] === params.get('value')));
    return route.fulfill({ json: matched.slice(0, Number(params.get('limit'))) });
  });
  await page.route('**' + path + '/book-0', (route) => {
    active[0] = { ...active[0], revision: 1, data: route.request().postDataJSON().data };
    return route.fulfill({ json: active[0] });
  });

  await page.goto('/app');
  const portal = page.getByRole('region', { name: 'Modules', exact: true });
  await portal.getByRole('button', { name: 'View modules' }).click();
  const picker = portal.getByLabel('Module', { exact: true });
  await expect(picker.getByRole('option')).toHaveText(['Choose a module', 'Library', 'Other']);
  await picker.selectOption('reading_tracker');
  await portal.getByRole('checkbox', { name: 'Remember this module on this device' }).check();
  await page.reload();
  await portal.getByRole('button', { name: 'View modules' }).click();
  await expect(picker).toHaveValue('reading_tracker');
  const search = portal.getByRole('searchbox', { name: 'Search records' });
  await search.fill('  dune %  ');
  await search.press('Enter');
  await expect(portal.getByRole('status')).toContainText('Search results for “dune %”');
  await expect(portal.getByRole('cell', { name: 'Dune % 21', exact: true })).toHaveCount(0);
  await portal.getByRole('button', { name: 'More records' }).click();
  await expect(portal.getByRole('cell', { name: 'Dune % 21', exact: true })).toBeVisible();
  await expect(portal.getByRole('cell', { name: 'Foundation', exact: true })).toHaveCount(0);

  const first = portal.getByRole('row').filter({ has: page.getByRole('cell', { name: 'Dune % 1', exact: true }) });
  await first.getByRole('button', { name: 'Edit' }).click();
  await portal.getByLabel('Title', { exact: true }).fill('Renamed book');
  await portal.getByRole('button', { name: 'Save record' }).click();
  await expect(first).toHaveCount(0);
  await expect(portal.getByRole('cell', { name: 'Renamed book' })).toHaveCount(0);

  await portal.getByRole('button', { name: 'View archived records' }).click();
  await expect(portal.getByRole('cell', { name: 'Dune % archived' })).toBeVisible();
  await search.fill('unknown title');
  await search.press('Enter');
  await expect(portal.getByRole('status')).toContainText('No records match “unknown title”.');
  const form = portal.getByRole('search', { name: 'Module records' });
  expect(await form.evaluate((element) => element.scrollWidth <= element.clientWidth)).toBe(true);
  await portal.getByRole('button', { name: 'Clear search' }).click();
  await expect(search).toHaveValue('');
  await expect(portal.getByRole('cell', { name: 'Dune % archived' })).toBeVisible();
  await portal.getByLabel('Filter field').selectOption('status');
  await portal.getByLabel('Filter value').selectOption('Finished');
  await portal.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(portal.getByRole('status')).toContainText('No records match these filters.');
  await portal.getByLabel('Filter value').selectOption('Reading');
  await portal.getByRole('button', { name: 'Search', exact: true }).click();
  await expect(portal.getByRole('cell', { name: 'Dune % archived' })).toBeVisible();
});

test('private feedback is submitted, reviewed and refreshed by the creator', async ({ page }) => {
  await setup(page, { canReviewFeedback: true });
  let item;
  await page.route('**/api/v1/feedback', (route) => {
    if (route.request().method() === 'GET') return route.fulfill({ json: item ? [item] : [] });
    item = { ...route.request().postDataJSON(), id: 'request', status: 'SUBMITTED', revision: 0 };
    return route.fulfill({ status: 201, json: item });
  });
  await page.route('**/api/v1/admin/feedback', (route) => route.fulfill({ json: [item] }));
  await page.route('**/api/v1/admin/feedback/request/status', (route) => {
    expect(route.request().postDataJSON()).toEqual({ status: 'UNDER_REVIEW', revision: 0 });
    item = { ...item, status: 'UNDER_REVIEW', revision: 1 };
    return route.fulfill({ json: item });
  });
  await page.goto('/app');
  const privatePanel = page.getByRole('region', { name: 'Private feedback' });
  const review = page.getByRole('region', { name: 'Review feedback' });
  await privatePanel.getByLabel('Feature request title').fill('Add notes');
  await privatePanel.getByLabel('Description').fill('An optional notes field for every book.');
  await privatePanel.getByRole('button', { name: 'Submit feature request' }).click();
  await expect(privatePanel.getByText('Submitted', { exact: true })).toBeVisible();
  await expect(review).toHaveCount(0);
  await page.getByRole('link', { name: 'Admin Studio' }).click();
  await expect(page).toHaveURL(/\/admin$/);
  await expect(privatePanel).toHaveCount(0);
  await review.getByRole('button', { name: 'View review queue' }).click();
  await review.getByRole('button', { name: 'Start review' }).click();
  await expect(review.getByText('Under review', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'User portal' }).click();
  await privatePanel.getByRole('button', { name: 'View my requests' }).click();
  await expect(privatePanel.getByText('Under review', { exact: true })).toBeVisible();
});

test('rollback is submitted and approved before changing the active version', async ({ page }) => {
  await setup(page, { canPublishModules: true, canApproveReleases: true });
  const path = '**/api/v1/admin/modules/reading_tracker/releases';
  let activeVersion = 2;
  let rollback;
  await page.route(path, (route) => {
    if (route.request().method() === 'POST') {
      expect(route.request().postDataJSON()).toEqual({ kind: 'ROLLBACK', version: 1, revision: 3 });
      rollback = { id: 'rollback', kind: 'ROLLBACK', state: 'IN_REVIEW', targetVersion: 1,
        targetRevision: 3, definition: { name: 'Reading Tracker', fields: [], form: [], columns: [] } };
      return route.fulfill({ status: 201, json: rollback });
    }
    return route.fulfill({ json: {
      activeVersion, releases: rollback ? [rollback] : [],
      publishedVersions: [{ version: 2, revision: 0 }, { version: 1, revision: 3 }],
    } });
  });
  await page.route(path + '/rollback/review', (route) => {
    rollback = { ...rollback, state: 'APPROVED' };
    return route.fulfill({ json: rollback });
  });
  await page.route(path + '/rollback/apply', (route) => {
    expect(rollback.state).toBe('APPROVED');
    activeVersion = 1;
    rollback = { ...rollback, state: 'PUBLISHED' };
    return route.fulfill({ json: rollback });
  });

  await page.goto('/admin');
  await page.getByLabel('Release module key').fill('reading_tracker');
  await page.getByRole('button', { name: 'Load releases' }).click();
  await page.getByLabel('Restore a published version').selectOption('1');
  await page.getByRole('button', { name: 'Submit rollback for review' }).click();
  await expect(page.getByText('In review', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Apply rollback' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Save review' }).click();
  await page.getByRole('button', { name: 'Apply rollback' }).click();
  await expect(page.getByText('Active version 1', { exact: false })).toBeVisible();
});

test('publisher selects approved releases from different modules and applies one batch', async ({ page }) => {
  await setup(page, { canPublishModules: true });
  let appliedBatch;
  const fixtures = [
    { key: 'reading_tracker', id: 'reading-release', kind: 'PUBLISH', version: 2 },
    { key: 'reading_notes', id: 'notes-release', kind: 'ROLLBACK', version: 1 },
  ];
  for (const fixture of fixtures) {
    await page.route('**/api/v1/admin/modules/' + fixture.key + '/releases', (route) => route.fulfill({ json: {
      activeVersion: appliedBatch ? fixture.version : 1,
      publishedVersions: [],
      releases: [{ id: fixture.id, kind: fixture.kind, targetVersion: fixture.version,
        state: appliedBatch ? 'PUBLISHED' : 'APPROVED', batchId: appliedBatch, definition: { name: fixture.key } }],
    } }));
  }
  await page.route('**/api/v1/admin/module-release-batches', (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    const body = route.request().postDataJSON();
    expect(body.releaseIds).toEqual(['reading-release', 'notes-release']);
    expect(body.batchId).toMatch(/^[0-9a-f-]{36}$/);
    appliedBatch = body.batchId;
    return route.fulfill({ json: { id: appliedBatch, releases: fixtures } });
  });

  await page.goto('/admin');
  const key = page.getByLabel('Release module key');
  for (const fixture of fixtures) {
    await key.fill(fixture.key);
    await page.getByRole('button', { name: 'Load releases' }).click();
    await page.getByRole('button', { name: 'Add to release batch' }).click();
  }
  const batch = page.getByRole('group', { name: 'Release batch' });
  await expect(batch.getByText('reading_tracker · Publish version 2')).toBeVisible();
  await expect(batch.getByText('reading_notes · Restore version 1')).toBeVisible();
  await batch.getByRole('button', { name: 'Apply release batch' }).click();
  await expect(page.getByText('Release batch applied.')).toBeVisible();
  await expect(batch).toHaveCount(0);
  await expect(page.getByText(/^Batch [0-9a-f-]{36}$/)).toBeVisible();
});

test('user links and unlinks a target using a published relationship', async ({ page }) => {
  await setup(page);
  const definition = {
    name: 'Reading Tracker', fields: [{ id: 'title', label: 'Title', type: 'TEXT', required: true }],
    form: ['title'], columns: ['title'],
    relationships: [{ key: 'related', label: 'Related books', targetModule: 'books', cardinality: 'MANY_TO_MANY' }],
  };
  const source = { id: 'source', schemaVersion: 1, revision: 0, data: { title: 'Dune' } };
  const target = { id: 'target', schemaVersion: 1, revision: 0, data: { title: 'Dune Messiah' } };
  let linked = false;
  await page.route('**' + modules, (route) => route.fulfill({ json: [
    { id: 'tracker', key: 'reading_tracker', version: 1, revision: 0, definition },
    { id: 'books', key: 'books', version: 1, revision: 0, definition: { ...definition, name: 'Books', relationships: [] } },
  ] }));
  await page.route('**' + modules + '/reading_tracker/records?limit=20', (route) => route.fulfill({ json: [source] }));
  await page.route('**' + modules + '/books/records?limit=20', (route) => route.fulfill({ json: [target] }));
  const path = '**' + modules + '/reading_tracker/records/source/relationships/related';
  await page.route(path, (route) => route.fulfill({ json: linked ? [target] : [] }));
  await page.route(path + '/target', (route) => {
    expect(route.request().headers()['x-csrf-token']).toBe('fixture-csrf');
    linked = route.request().method() === 'PUT';
    return route.fulfill({ status: 204 });
  });

  await page.goto('/app');
  await page.getByRole('button', { name: 'View modules' }).click();
  await page.getByLabel('Module', { exact: true }).selectOption('reading_tracker');
  await page.getByRole('button', { name: 'View records' }).click();
  await page.getByRole('button', { name: 'Record links' }).click();
  const links = page.getByRole('region', { name: 'Record links' });
  await links.getByLabel('Relationship', { exact: true }).selectOption('related');
  await links.getByRole('button', { name: 'Find target records' }).click();
  await links.getByLabel('Target record').selectOption('target');
  await links.getByRole('button', { name: 'Link record', exact: true }).click();
  await expect(links.getByText('Record linked.')).toBeVisible();
  await links.getByRole('button', { name: 'Unlink', exact: true }).click();
  await expect(links.getByText('No linked records.')).toBeVisible();
});

test('creates a record with a required target in a shared workspace', async ({ page }) => {
  await setup(page);
  const root = '/api/v1/workspaces/shared/modules';
  const definition = {
    name: 'Reading Tracker', fields: [{ id: 'title', label: 'Title', type: 'TEXT', required: true }],
    form: ['title'], columns: ['title'],
    relationships: [{ key: 'book', label: 'Book', targetModule: 'books', cardinality: 'MANY_TO_ONE', required: true }],
  };
  await page.route('**/api/v1/workspaces', (route) => route.fulfill({
    json: [{ id: 'shared', name: 'Reading club', kind: 'SHARED', canWriteRecords: true }],
  }));
  await page.route('**' + root, (route) => route.fulfill({ json: [
    { id: 'tracker', key: 'reading_tracker', version: 1, revision: 0, definition },
    { id: 'books', key: 'books', version: 1, revision: 0, definition: { ...definition, name: 'Books', relationships: [] } },
  ] }));
  await page.route('**' + root + '/books/records?limit=20', (route) => route.fulfill({ json: [
    { id: 'book', ownerId: 'another-manager', schemaVersion: 1, revision: 0, data: { title: 'Dune' } },
  ] }));
  await page.route('**' + root + '/reading_tracker/records', (route) => {
    expect(route.request().postDataJSON()).toEqual({ data: { title: 'Reading session' }, links: { book: ['book'] } });
    return route.fulfill({
      status: 201,
      json: { id: 'record', ownerId: 'reader', schemaVersion: 1, revision: 0, data: { title: 'Reading session' } },
    });
  });

  await page.goto('/app');
  await page.getByRole('button', { name: 'View workspaces' }).click();
  await page.getByLabel('Workspace', { exact: true }).selectOption('shared');
  await page.getByRole('button', { name: 'Open workspace modules' }).click();
  await page.getByRole('button', { name: 'View modules' }).click();
  await page.getByLabel('Module', { exact: true }).selectOption('reading_tracker');
  await page.getByRole('button', { name: 'New record' }).click();
  await page.getByLabel('Title', { exact: true }).fill('Reading session');
  await page.getByRole('button', { name: 'Load targets for Book' }).click();
  await page.getByLabel('Book (required)').selectOption('book');
  await page.getByRole('button', { name: 'Save record' }).click();
  await expect(page.getByRole('cell', { name: 'Reading session' })).toBeVisible();
});
