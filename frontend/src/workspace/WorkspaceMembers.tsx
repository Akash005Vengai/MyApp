import { useState, type FormEvent } from 'react';
import { listMemberRoles, listMembers, removeMember, setMemberRole, workspaceError, type RoleOption, type WorkspaceMember } from './api';

interface Props {
  workspaceId: string;
  userId: string;
  disabled: boolean;
}

const userIdPattern = '[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}';

const viewerRole = { code: 'WORKSPACE_VIEWER', name: 'Viewer' };
const managerRole = { code: 'WORKSPACE_MANAGER', name: 'Manager' };

export function WorkspaceMembers({ workspaceId, userId, disabled }: Props) {
  const [members, setMembers] = useState<WorkspaceMember[] | null | undefined>(undefined);
  const [customRoles, setCustomRoles] = useState<RoleOption[]>([]);
  const [busy, setBusy] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const owner = members?.some((member) => member.id === userId && member.owner) ?? false;
  const blocked = disabled || busy;
  const roleOptions = owner ? [viewerRole, managerRole, ...customRoles] : [viewerRole];
  const roleLabels = new Map([viewerRole, managerRole, ...customRoles].map((role) => [role.code, role.name]));

  async function update(action?: () => Promise<void>, success?: string) {
    setBusy(true);
    setError('');
    setMessage('');
    try {
      if (action) await action();
      const refreshed = await listMembers(workspaceId);
      setMembers(refreshed);
      if (refreshed?.some((member) => member.id === userId && member.owner)) {
        setCustomRoles(await listMemberRoles(workspaceId));
      } else {
        setCustomRoles([]);
      }
      if (success) setMessage(success);
    } catch (cause) {
      setError(workspaceError(cause, 'Could not update the member list. Try again.'));
    } finally {
      setBusy(false);
    }
  }

  function save(event: FormEvent<HTMLFormElement>, existingId?: string) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const target = existingId ?? String(data.get('userId') ?? '').trim();
    const role = String(data.get('role') ?? '');
    void update(async () => {
      await setMemberRole(workspaceId, target, role);
      if (!existingId) form.reset();
    }, 'Member role saved.');
  }

  return (
    <div className="mt-5 space-y-3">
      <button type="button" className="button-secondary" disabled={blocked} onClick={() => void update()}>
        {members === undefined ? 'Manage members' : 'Refresh members'}
      </button>
      {members === null && <p className="text-sm">Member management is unavailable for this workspace.</p>}
      {members && (
        <>
          <ul className="space-y-4">
            {members.map((member) => {
              const mayEdit = !member.owner && member.id !== userId && (owner || member.role !== 'WORKSPACE_MANAGER');
              return (
                <li key={member.id} className="space-y-2">
                  <p className="text-sm"><strong>{member.displayName}</strong> · {
                    member.owner ? 'Owner' : member.role ? roleLabels.get(member.role) ?? member.role : 'No role'
                  }</p>
                  {mayEdit && (
                    <div className="flex flex-wrap gap-2">
                      {owner && (
                        <form className="flex flex-wrap gap-2" onSubmit={(event) => save(event, member.id)}>
                          <select key={member.role} name="role" className="workspace-select" disabled={blocked}
                            aria-label={'Role for ' + member.displayName} defaultValue={member.role ?? 'WORKSPACE_VIEWER'}>
                            {roleOptions.map((role) => <option key={role.code} value={role.code}>{role.name}</option>)}
                          </select>
                          <button className="button-secondary" disabled={blocked}>Save role</button>
                        </form>
                      )}
                      {confirmRemove === member.id ? (
                        <>
                          <button type="button" className="button-secondary" disabled={blocked} onClick={() => {
                            setConfirmRemove(null);
                            void update(() => removeMember(workspaceId, member.id), 'Member removed.');
                          }}>Confirm removal</button>
                          <button type="button" className="button-secondary" disabled={blocked}
                            onClick={() => setConfirmRemove(null)}>Cancel</button>
                        </>
                      ) : (
                        <button type="button" className="button-secondary" disabled={blocked}
                          onClick={() => setConfirmRemove(member.id)}>Remove {member.displayName}</button>
                      )}
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
          <form className="identity-form mt-4" onSubmit={(event) => save(event)}>
            <label htmlFor="workspace-member-id">Member user ID</label>
            <input id="workspace-member-id" name="userId" required pattern={userIdPattern}
              spellCheck={false} autoComplete="off" disabled={blocked} />
            <label htmlFor="workspace-member-role">Member role</label>
            <select id="workspace-member-role" name="role" className="workspace-select" disabled={blocked}>
              {roleOptions.map((role) => <option key={role.code} value={role.code}>{role.name}</option>)}
            </select>
            <button className="button-primary" disabled={blocked}>Add member</button>
          </form>
        </>
      )}
      {message && <p className="text-sm" aria-live="polite">{message}</p>}
      {error && <p className="form-error text-sm" role="alert">{error}</p>}
    </div>
  );
}
