import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import {
  deleteRole, listRoleCatalog, saveRole, type RoleCatalog, type RoleDefinition, type RoleScope,
} from './rolesApi';

const permissionLabels: Record<string, string> = {
  'user.invite': 'Invite users',
  'user.manage': 'Manage ordinary accounts',
  'module.configure': 'Build and submit module drafts',
  'release.approve': 'Review module releases',
  'feedback.review': 'Review private feedback',
  'workspace.read': 'Open the workspace',
  'record.read': 'Read workspace records',
  'record.write.own': 'Create records and edit own records',
};

function roleError(error: unknown, fallback: string) {
  if (error instanceof ApiError) {
    if (error.status === 401) return 'Your session ended. Sign in again.';
    if (error.status === 403) return 'You do not have permission for this operation.';
    if (error.status === 400) return 'Check the role name, code and selected permissions.';
    if (error.status === 404) return 'This role is no longer available. Refresh roles.';
    if (error.status === 409) return 'The code is in use, the role changed, or it still has assignments. Refresh roles before trying again.';
  }
  return fallback;
}

export function RolesPanel({ catalog, onCatalog, disabled }: {
  catalog: RoleCatalog | null;
  onCatalog: (catalog: RoleCatalog) => void;
  disabled: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [selected, setSelected] = useState('');
  const [busy, setBusy] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const current = catalog?.roles.find((role) => role.id === selected) ?? null;
  const blocked = busy || disabled;

  async function run(action: () => Promise<void>, fallback: string) {
    setError('');
    setNotice('');
    setBusy(true);
    try {
      await action();
    } catch (cause) {
      setError(roleError(cause, fallback));
    } finally {
      setBusy(false);
    }
  }

  function refresh() {
    void run(async () => {
      onCatalog(await listRoleCatalog());
      setOpen(true);
      setConfirmDelete(false);
    }, 'Could not load custom roles.');
  }

  function save(definition: Pick<RoleDefinition, 'code' | 'name' | 'scope' | 'permissions'>) {
    if (!catalog) return;
    void run(async () => {
      const saved = await saveRole(definition, current);
      onCatalog({ ...catalog, roles: [...catalog.roles.filter((role) => role.id !== saved.id), saved]
        .sort((left, right) => left.code.localeCompare(right.code)) });
      setSelected(saved.id);
      setConfirmDelete(false);
      setNotice('Custom role saved.');
    }, 'Could not save the role.');
  }

  function remove() {
    if (!catalog || !current) return;
    void run(async () => {
      await deleteRole(current);
      onCatalog({ ...catalog, roles: catalog.roles.filter((role) => role.id !== current.id) });
      setSelected('');
      setConfirmDelete(false);
      setNotice('Custom role deleted.');
    }, 'Could not delete the role.');
  }

  return (
    <section className="mt-8" aria-labelledby="roles-heading">
      <h3 id="roles-heading" className="text-lg font-semibold">Custom roles</h3>
      <button type="button" className="button-secondary mt-3" disabled={blocked} onClick={refresh}>
        {open ? 'Refresh roles' : 'Manage roles'}
      </button>
      {open && catalog && (
        <div className="identity-form mt-4">
          <label htmlFor="custom-role">Role to edit</label>
          <select id="custom-role" className="workspace-select" value={current?.id ?? ''} disabled={blocked}
            onChange={(event) => {
              setSelected(event.target.value);
              setConfirmDelete(false);
              setError('');
              setNotice('');
            }}>
            <option value="">New custom role</option>
            {catalog.roles.map((role) => <option key={role.id} value={role.id}>{role.name} ({role.code})</option>)}
          </select>
          <RoleForm key={current ? current.id + '-' + current.revision : 'new'} current={current} catalog={catalog}
            disabled={blocked} onSave={save} />
          {current && (confirmDelete ? (
            <div className="flex flex-wrap gap-2">
              <button className="button-secondary" type="button" disabled={blocked} onClick={remove}>Confirm role deletion</button>
              <button className="button-secondary" type="button" disabled={blocked}
                onClick={() => setConfirmDelete(false)}>Cancel</button>
            </div>
          ) : (
            <button className="button-secondary" type="button" disabled={blocked}
              onClick={() => setConfirmDelete(true)}>Delete role</button>
          ))}
        </div>
      )}
      {notice && <p className="mt-3 text-sm" aria-live="polite">{notice}</p>}
      {error && <p className="form-error mt-3 text-sm" role="alert">{error}</p>}
    </section>
  );
}

function RoleForm({ current, catalog, disabled, onSave }: {
  current: RoleDefinition | null;
  catalog: RoleCatalog;
  disabled: boolean;
  onSave: (definition: Pick<RoleDefinition, 'code' | 'name' | 'scope' | 'permissions'>) => void;
}) {
  const [scope, setScope] = useState<RoleScope>(current?.scope ?? 'GLOBAL');
  const permissions = scope === 'GLOBAL' ? catalog.globalPermissions : catalog.workspacePermissions;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    onSave({
      scope,
      code: String(fields.get('code') ?? ''),
      name: String(fields.get('name') ?? '').trim(),
      permissions: fields.getAll('permission').map(String),
    });
  }

  return (
    <form className="identity-form mt-2" onSubmit={submit}>
      <label htmlFor="custom-role-code">Role code</label>
      <input id="custom-role-code" name="code" defaultValue={current?.code} readOnly={current !== null}
        placeholder="CUSTOM_EXAMPLE" pattern="CUSTOM_[A-Z][A-Z0-9_]{0,40}" maxLength={48}
        required spellCheck={false} autoComplete="off" disabled={disabled} />
      <label htmlFor="custom-role-name">Role name</label>
      <input id="custom-role-name" name="name" defaultValue={current?.name} maxLength={120} required disabled={disabled} />
      <label htmlFor="custom-role-scope">Role scope</label>
      <select id="custom-role-scope" className="workspace-select" value={scope} disabled={disabled || current !== null}
        onChange={(event) => setScope(event.target.value === 'GLOBAL' ? 'GLOBAL' : 'WORKSPACE')}>
        <option value="GLOBAL">Global</option>
        <option value="WORKSPACE">Shared workspace</option>
      </select>
      <fieldset key={scope} className="mt-2 space-y-1" disabled={disabled}>
        <legend className="text-sm font-medium">Permissions</legend>
        {permissions.map((permission) => (
          <label className="flex items-center gap-2" key={permission}>
            <input type="checkbox" name="permission" value={permission}
              required={permission === 'workspace.read'} defaultChecked={
                permission === 'workspace.read' || current?.permissions.includes(permission)
              } />
            {permissionLabels[permission] ?? permission}
          </label>
        ))}
      </fieldset>
      <button className="button-primary" disabled={disabled}>{current ? 'Save role changes' : 'Create role'}</button>
    </form>
  );
}
