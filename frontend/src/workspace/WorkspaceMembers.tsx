import { useState, type FormEvent } from 'react';
import { listMembers, removeMember, setMemberRole, workspaceError, type WorkspaceMember, type WorkspaceRole } from './api';

interface Props {
  workspaceId: string;
  userId: string;
  disabled: boolean;
}

const userIdPattern = '[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}';

function roleLabel(role: WorkspaceRole | null) {
  if (role === 'WORKSPACE_MANAGER') return 'Manager';
  if (role === 'WORKSPACE_VIEWER') return 'Viewer';
  return 'No role';
}

export function WorkspaceMembers({ workspaceId, userId, disabled }: Props) {
  const [members, setMembers] = useState<WorkspaceMember[] | null | undefined>(undefined);
  const [busy, setBusy] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const owner = members?.some((member) => member.id === userId && member.owner) ?? false;
  const blocked = disabled || busy;

  async function update(action?: () => Promise<void>, success?: string) {
    setBusy(true);
    setError('');
    setMessage('');
    try {
      if (action) await action();
      setMembers(await listMembers(workspaceId));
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
    const role = data.get('role') === 'WORKSPACE_MANAGER' ? 'WORKSPACE_MANAGER' : 'WORKSPACE_VIEWER';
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
                  <p className="text-sm"><strong>{member.displayName}</strong> · {member.owner ? 'Owner' : roleLabel(member.role)}</p>
                  {mayEdit && (
                    <div className="flex flex-wrap gap-2">
                      {owner && (
                        <form className="flex flex-wrap gap-2" onSubmit={(event) => save(event, member.id)}>
                          <select key={member.role} name="role" className="workspace-select" disabled={blocked}
                            aria-label={'Role for ' + member.displayName} defaultValue={member.role ?? 'WORKSPACE_VIEWER'}>
                            <option value="WORKSPACE_VIEWER">Viewer</option>
                            <option value="WORKSPACE_MANAGER">Manager</option>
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
              <option value="WORKSPACE_VIEWER">Viewer</option>
              {owner && <option value="WORKSPACE_MANAGER">Manager</option>}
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
