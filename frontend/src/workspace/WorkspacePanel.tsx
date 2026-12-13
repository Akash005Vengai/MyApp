import { useState, type FormEvent } from 'react';
import { createWorkspace, listWorkspaces, workspaceError, type Workspace } from './api';
import { WorkspaceMembers } from './WorkspaceMembers';

export function WorkspacePanel({ userId, disabled, onOpen }: {
  userId: string; disabled: boolean; onOpen: (workspace: Workspace) => void;
}) {
  const [directory, setDirectory] = useState<Workspace[] | null>(null);
  const [selected, setSelected] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const workspace = directory?.find((item) => item.id === selected);

  async function refresh() {
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const workspaces = await listWorkspaces();
      setDirectory(workspaces);
      setSelected((previous) => workspaces.some((item) => item.id === previous) ? previous : null);
    } catch (cause) {
      setError(workspaceError(cause, 'Could not load workspaces. Try again.'));
    } finally {
      setBusy(false);
    }
  }

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const name = String(new FormData(form).get('name') ?? '').trim();
    setError('');
    setMessage('');
    if (!name) {
      setError('Enter a workspace name.');
      return;
    }
    setBusy(true);
    try {
      const created = await createWorkspace(name);
      setDirectory((current) => [...(current ?? []), created]);
      setSelected(created.id);
      setMessage('Shared workspace created.');
      form.reset();
    } catch (cause) {
      setError(workspaceError(cause, 'Could not create the workspace. Try again.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mt-8" aria-labelledby="workspace-heading">
      <h3 id="workspace-heading" className="text-lg font-semibold">Workspaces</h3>
      <button type="button" className="button-secondary mt-3" onClick={() => void refresh()} disabled={disabled || busy}>
        {directory === null ? 'View workspaces' : 'Refresh workspaces'}
      </button>
      {directory !== null && (
        <>
          <label className="mt-4 block text-sm font-medium" htmlFor="workspace-select">Workspace</label>
          <select id="workspace-select" className="workspace-select mt-1 w-full"
            value={selected ?? ''} disabled={disabled || busy}
            onChange={(event) => setSelected(event.currentTarget.value || null)}>
            <option value="">Choose a workspace</option>
            {directory.map((item) => <option key={item.id} value={item.id}>
              {item.name} ({item.kind === 'PERSONAL' ? 'Personal' : 'Shared'})
            </option>)}
          </select>
          {workspace && <button type="button" className="button-secondary mt-3" disabled={busy || disabled}
            onClick={() => onOpen(workspace)}>Open workspace modules</button>}
          {workspace?.kind === 'SHARED'  && (
            <WorkspaceMembers key={workspace.id} workspaceId={workspace.id} userId={userId} disabled={disabled || busy} />
          )}
          <form className="identity-form mt-5" onSubmit={(event) => void create(event)}>
            <label htmlFor="workspace-name">New workspace name</label>
            <input id="workspace-name" name="name" maxLength={120} required disabled={disabled || busy} />
            <button className="button-primary" disabled={disabled || busy}>Create shared workspace</button>
          </form>
          <details className="mt-3 text-sm">
            <summary className="cursor-pointer">Your user ID</summary>
            <code className="mt-2 block select-all break-all">{userId}</code>
          </details>
        </>
      )}
      {message && <p className="mt-3 text-sm" aria-live="polite">{message}</p>}
      {error && <p className="form-error mt-3 text-sm" role="alert">{error}</p>}
    </section>
  );
}
