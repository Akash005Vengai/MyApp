import { mutate, request, requireStatus } from '../api';

export type RoleScope = 'GLOBAL' | 'WORKSPACE';

export interface RoleDefinition {
  id: string;
  code: string;
  name: string;
  scope: RoleScope;
  revision: number;
  permissions: string[];
}

export interface RoleCatalog {
  roles: RoleDefinition[];
  globalPermissions: string[];
  workspacePermissions: string[];
}

const path = '/admin/roles';

export async function listRoleCatalog(): Promise<RoleCatalog> {
  const response = await request(path);
  requireStatus(response, 200);
  return response.json() as Promise<RoleCatalog>;
}

export async function saveRole(
  definition: Pick<RoleDefinition, 'code' | 'name' | 'scope' | 'permissions'>,
  current: RoleDefinition | null,
): Promise<RoleDefinition> {
  const { name, permissions } = definition;
  const response = current
    ? await mutate(path + '/' + encodeURIComponent(current.id), { name, permissions, revision: current.revision }, 200, 'PUT')
    : await mutate(path, definition, 201);
  return response.json() as Promise<RoleDefinition>;
}

export async function deleteRole(role: RoleDefinition): Promise<void> {
  await mutate(path + '/' + encodeURIComponent(role.id) + '?revision=' + role.revision, null, 204, 'DELETE');
}
