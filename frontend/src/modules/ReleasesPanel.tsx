import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { applyRelease, applyReleaseBatch, listReleases, reviewRelease, submitRelease, type Release, type ReleaseOverview } from './releasesApi';

interface SelectedRelease {
  module: string;
  id: string;
  version: number;
  kind: Release['kind'];
}

interface BatchSelection {
  id: string;
  releases: SelectedRelease[];
}

const stateLabels = {
  IN_REVIEW: 'In review', CHANGES_REQUESTED: 'Changes requested', APPROVED: 'Approved', PUBLISHED: 'Applied',
};

function failure(cause: unknown) {
  if (cause instanceof ApiError) {
    if (cause.status === 403) return 'This operation requires permission or an independent reviewer.';
    if (cause.status === 404) return 'The module or release could not be found.';
    if (cause.status === 409) return 'The release is stale or not ready. Reload the release history.';
    if (cause.status === 422) return cause.detail || 'This change is incompatible with the module definition or stored records.';
  }
  return 'Could not complete the release operation. Try again.';
}

export function ReleasesPanel({ canApprove, canApply }: { canApprove: boolean; canApply: boolean }) {
  const [key, setKey] = useState('');
  const [loadedKey, setLoadedKey] = useState('');
  const [overview, setOverview] = useState<ReleaseOverview | null>(null);
  const [rollbackVersion, setRollbackVersion] = useState('');
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [batch, setBatch] = useState<BatchSelection | null>(null);

  async function load(module: string) {
    const result = await listReleases(module);
    setLoadedKey(module);
    setOverview(result);
    setRollbackVersion('');
  }

  async function run(action: () => Promise<void>, success?: string) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
      if (success) {
        setNotice(success);
        try {
          await load(loadedKey);
        } catch {
          setOverview(null);
          setError('The change was saved. Load releases again to see the updated history.');
        }
      }
    } catch (cause) {
      setError(failure(cause));
    } finally {
      setBusy(false);
    }
  }

  function review(event: FormEvent<HTMLFormElement>, release: Release) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const decision = values.get('decision') === 'CHANGES_REQUESTED' ? 'CHANGES_REQUESTED' : 'APPROVED';
    void run(() => reviewRelease(loadedKey, release.id, decision, String(values.get('comment') ?? '').trim()),
      'Review saved.');
  }

  function replaceSelection(releases: SelectedRelease[]) {
    setBatch(releases.length ? { id: crypto.randomUUID(), releases } : null);
  }

  function addToBatch(release: Release) {
    const retained = batch?.releases.filter((item) => item.module !== loadedKey) ?? [];
    if (retained.length >= 20) {
      setError('Choose at most 20 modules per batch.');
      return;
    }
    setError('');
    replaceSelection([...retained, {
      module: loadedKey, id: release.id, version: release.targetVersion, kind: release.kind,
    }]);
  }

  const alternatives = overview?.publishedVersions.filter((item) => item.version !== overview.activeVersion) ?? [];
  return <section id="releases" className="mt-8" aria-labelledby="release-heading">
    <h3 id="release-heading" className="text-lg font-semibold">Releases</h3>
    <form className="identity-form mt-3" onSubmit={(event) => {
      event.preventDefault();
      setOverview(null);
      void run(() => load(key.trim()));
    }}>
      <label htmlFor="release-module-key">Release module key</label>
      <input id="release-module-key" value={key} required maxLength={60} pattern="[a-z][a-z0-9_]{0,59}"
        onChange={(event) => setKey(event.currentTarget.value)} disabled={busy} />
      <button className="button-secondary" disabled={busy}>Load releases</button>
    </form>
    {canApply && batch && <div className="my-4 rounded-lg border p-3" role="group" aria-label="Release batch">
      <h4 className="font-medium">Release batch</h4>
      <ul className="my-2 space-y-2">
        {batch.releases.map((item) => <li key={item.id} className="flex flex-wrap items-center gap-2 text-sm">
          <span>{item.module} · {item.kind === 'ROLLBACK' ? 'Restore' : 'Publish'} version {item.version}</span>
          <button type="button" className="button-secondary" disabled={busy} onClick={() => {
            replaceSelection(batch.releases.filter((entry) => entry.id !== item.id));
          }}>Remove {item.module}</button>
        </li>)}
      </ul>
      <button type="button" className="button-primary" disabled={busy || batch.releases.length < 2}
        onClick={() => void run(async () => {
          await applyReleaseBatch(batch.id, batch.releases.map((release) => release.id));
          setBatch(null);
        }, 'Release batch applied.')}>Apply release batch</button>
    </div>}
    {overview && <div className="mt-4">
      <p className="text-sm">{loadedKey} · {overview.activeVersion === null ? 'Unpublished' : 'Active version ' + overview.activeVersion}</p>
      {canApply && alternatives.length > 0 && <form className="identity-form mt-3" onSubmit={(event) => {
        event.preventDefault();
        const version = alternatives.find((item) => String(item.version) === rollbackVersion);
        if (version) void run(() => submitRelease(loadedKey, 'ROLLBACK', version), 'Rollback submitted for review.');
      }}>
        <label htmlFor="rollback-version">Restore a published version</label>
        <select className="workspace-select" id="rollback-version" value={rollbackVersion} required disabled={busy}
          onChange={(event) => setRollbackVersion(event.currentTarget.value)}>
          <option value="">Choose a version</option>
          {alternatives.map((item) => <option key={item.version} value={item.version}>Version {item.version}</option>)}
        </select>
        <button className="button-secondary" disabled={busy}>Submit rollback for review</button>
      </form>}
      {overview.releases.length === 0 && <p className="mt-3 text-sm">No releases submitted.</p>}
      <ul className="mt-4 space-y-3">
        {overview.releases.map((release) => <li className="rounded-lg border p-3" key={release.id}>
          <p className="font-medium">{release.kind === 'ROLLBACK' ? 'Rollback to' : 'Publish'} version {release.targetVersion}</p>
          <p className="text-sm">{stateLabels[release.state]}{release.soloApproval ? ' · Solo approval' : ''}</p>
          {release.batchId && <p className="mt-1 break-all text-xs">Batch {release.batchId}</p>}
          {release.reviewComment && <p className="mt-2 whitespace-pre-wrap break-words text-sm">{release.reviewComment}</p>}
          <details className="my-2">
            <summary className="cursor-pointer text-sm">Submitted definition</summary>
            <pre className="mt-2 max-h-72 overflow-auto whitespace-pre-wrap break-words text-xs">
              {JSON.stringify(release.definition, null, 2)}
            </pre>
          </details>
          {canApprove && release.state === 'IN_REVIEW' && (
            <form className="identity-form" onSubmit={(event) => review(event, release)}>
              <label htmlFor={'decision-' + release.id}>Review decision</label>
              <select className="workspace-select" id={'decision-' + release.id} name="decision" disabled={busy}>
                <option value="APPROVED">Approve</option>
                <option value="CHANGES_REQUESTED">Request changes</option>
              </select>
              <label htmlFor={'comment-' + release.id}>Review comment</label>
              <textarea className="workspace-select" id={'comment-' + release.id} name="comment" maxLength={1000} disabled={busy} />
              <button className="button-secondary" disabled={busy}>Save review</button>
            </form>
          )}
          {canApply && release.state === 'APPROVED' && (
            <div className="flex flex-wrap gap-2">
              <button className="button-primary" type="button" disabled={busy}
                onClick={() => void run(async () => {
                  await applyRelease(loadedKey, release.id);
                  if (batch?.releases.some((item) => item.id === release.id)) {
                    replaceSelection(batch.releases.filter((item) => item.id !== release.id));
                  }
                }, release.kind === 'ROLLBACK' ? 'Rollback applied.' : 'Release published.')}>
                {release.kind === 'ROLLBACK' ? 'Apply rollback' : 'Apply release'}
              </button>
              <button className="button-secondary" type="button"
                disabled={busy || batch?.releases.some((item) => item.id === release.id)}
                onClick={() => addToBatch(release)}>Add to release batch</button>
            </div>
          )}
        </li>)}
      </ul>
    </div>}
    {error && <p className="form-error mt-3" role="alert">{error}</p>}
    {notice && <p className="mt-3" aria-live="polite">{notice}</p>}
  </section>;
}
