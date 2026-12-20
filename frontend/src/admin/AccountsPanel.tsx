import { useState } from 'react';
import { ApiError } from '../api';
import {
  accountPageSize, changeGlobalRole, changeStatus, listAccounts, type Account, type ManagedStatus,
} from './accountsApi';
import type { RoleDefinition } from './rolesApi';

const builtInRoles: Record<string, string> = {
  SUPER_ADMIN: 'Super Admin',
  RELEASE_ADMIN: 'Release Reviewer',
  MODULE_DEVELOPER: 'Module Developer',
  USER_MANAGEMENT_ADMIN: 'User Management Admin',
};

type Change =
  | { account: Account; status: ManagedStatus }
  | { account: Account; role: string; label: string; grant: boolean };

function actionLabel(change: Change) {
  if ('status' in change) return change.status === 'ACTIVE' ? 'Activate account' : 'Disable account';
  return (change.grant ? 'Grant ' : 'Revoke ') + change.label;
}

function accountError(error: unknown, fallback: string) {
  if (error instanceof ApiError) {
    if (error.status === 401) return 'Your session ended. Sign in again.';
    if (error.status === 403) return 'You do not have permission for this operation.';
    if (error.status === 404) return 'This account is no longer available.';
    if (error.status === 409) return 'The account state prevents this change. Refresh the list.';
  }
  return fallback;
}

export function AccountsPanel({ userId, canManageRoles, customRoles, refreshRoles, disabled }: {
  userId: string;
  canManageRoles: boolean;
  customRoles: RoleDefinition[];
  refreshRoles: () => Promise<void>;
  disabled: boolean;
}) {
  const [accounts, setAccounts] = useState<Account[] | null>(null);
  const [cursors, setCursors] = useState<(string | null)[]>([null]);
  const [pending, setPending] = useState<Change | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const blocked = busy || disabled;
  const last = accounts?.at(-1);
  const roles = new Map([
    ...Object.entries(builtInRoles),
    ...customRoles.map((role): [string, string] => [role.code, role.name + ' (' + role.code + ')']),
  ]);

  async function load(pages: (string | null)[]) {
    setBusy(true);
    setError('');
    setNotice('');
    setPending(null);
    try {
      setAccounts(await listAccounts(pages.at(-1) ?? null));
      setCursors(pages);
      if (canManageRoles) {
        try {
          await refreshRoles();
        } catch (cause) {
          setError(accountError(cause, 'Could not load custom roles. Refresh accounts to try again.'));
        }
      }
    } catch (cause) {
      if (cause instanceof ApiError && (cause.status === 401 || cause.status === 403)) {
        setAccounts(null);
        setCursors([null]);
      }
      setError(accountError(cause, 'Could not load accounts. Try again.'));
    } finally {
      setBusy(false);
    }
  }

  async function apply() {
    if (!pending || blocked) return;
    const change = pending;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      if ('status' in change) {
        await changeStatus(change.account.id, change.status);
      } else {
        await changeGlobalRole(change.account.id, change.role, change.grant);
      }
      setPending(null);
      setNotice('Account updated. Existing sessions for this user have ended.');
      try {
        setAccounts(await listAccounts(cursors.at(-1) ?? null));
      } catch (cause) {
        setAccounts(null);
        setError(accountError(cause, 'The change was saved. Reload accounts to see the updated list.'));
      }
    } catch (cause) {
      setPending(null);
      setError(accountError(cause, 'Could not update the account. Refresh before trying again.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mt-8" aria-labelledby="accounts-heading">
      <h3 id="accounts-heading" className="text-lg font-semibold">Accounts</h3>
      <button type="button" className="button-secondary mt-3" disabled={blocked}
        onClick={() => void load(cursors)}>{accounts === null ? 'View accounts' : 'Refresh accounts'}</button>
      {pending && (
        <div className="mt-4 space-y-2 border-t pt-3" role="group" aria-label="Confirm account change">
          <p className="text-sm">{actionLabel(pending)} for {pending.account.displayName}? This ends their active sessions.</p>
          <button type="button" className="button-primary" disabled={blocked}
            onClick={() => void apply()}>Confirm change</button>
          <button type="button" className="button-secondary ml-2" disabled={blocked}
            onClick={() => setPending(null)}>Cancel</button>
        </div>
      )}
      {error && <p className="form-error mt-3 text-sm" role="alert">{error}</p>}
      {notice && <p className="mt-3 text-sm" aria-live="polite">{notice}</p>}
      {accounts && (
        <>
          {accounts.length === 0 && <p className="mt-4 text-sm">No accounts on this page.</p>}
          <ul className="mt-4 space-y-4">
            {accounts.map((account) => {
              const self = account.id === userId;
              const mayChangeStatus = !self && (canManageRoles || account.globalRoles.length === 0);
              return (
                <li key={account.id} className="space-y-2 border-t pt-3" aria-label={account.displayName}>
                  <p className="font-medium">{account.displayName}</p>
                  <p className="break-all text-sm">{account.email}</p>
                  <p className="text-sm">{account.status === 'ACTIVE' ? 'Active' : account.status === 'DISABLED' ? 'Disabled' : 'Locked'}</p>
                  {account.globalRoles.length > 0 && (
                    <p className="text-sm">{account.globalRoles.map((role) => roles.get(role) ?? role).join(', ')}</p>
                  )}
                  <div className="flex flex-wrap gap-2">
                    {mayChangeStatus && (
                      <button type="button" className="button-secondary" disabled={blocked}
                        onClick={() => setPending({ account, status: account.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE' })}>
                        {account.status === 'ACTIVE' ? 'Disable account' : 'Activate account'}
                      </button>
                    )}
                    {canManageRoles && !self && Array.from(roles, ([role, label]) => {
                      const grant = !account.globalRoles.includes(role);
                      const change = { account, role, label, grant };
                      return <button type="button" className="button-secondary" key={role}
                        disabled={blocked || (grant && account.status !== 'ACTIVE')}
                        onClick={() => setPending(change)}>{actionLabel(change)}</button>;
                    })}
                  </div>
                </li>
              );
            })}
          </ul>
          <div className="mt-4 flex flex-wrap gap-2">
            {cursors.length > 1 && <button type="button" className="button-secondary" disabled={blocked}
              onClick={() => void load(cursors.slice(0, -1))}>Previous page</button>}
            {last && accounts.length === accountPageSize && (
              <button type="button" className="button-secondary" disabled={blocked}
                onClick={() => void load([...cursors, last.id])}>Next page</button>
            )}
          </div>
        </>
      )}
    </section>
  );
}
