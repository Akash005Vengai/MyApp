import { mutate, request, requireStatus } from '../api';

export type ManagedStatus = 'ACTIVE' | 'DISABLED';
export type GlobalRole = 'SUPER_ADMIN' | 'USER_MANAGEMENT_ADMIN' | 'RELEASE_ADMIN' | 'MODULE_DEVELOPER';

export interface Account {
  id: string;
  email: string;
  displayName: string;
  status: ManagedStatus | 'LOCKED';
  globalRoles: string[];
}

const usersPath = '/admin/users';
export const accountPageSize = 20;

export async function listAccounts(after: string | null): Promise<Account[]> {
  const query = new URLSearchParams({ limit: String(accountPageSize) });
  if (after) query.set('after', after);
  const response = await request(usersPath + '?' + query);
  requireStatus(response, 200);
  return response.json() as Promise<Account[]>;
}

export async function changeStatus(id: string, status: ManagedStatus): Promise<void> {
  await mutate(usersPath + '/' + encodeURIComponent(id) + '/status', { status }, 204, 'PUT');
}

export async function changeGlobalRole(id: string, role: GlobalRole, grant: boolean): Promise<void> {
  await mutate(usersPath + '/' + encodeURIComponent(id) + '/global-roles/' + encodeURIComponent(role),
    null, 204, grant ? 'PUT' : 'DELETE');
}
