import { ApiError, mutate, request, requireStatus } from '../api';

export interface Workspace {
  id: string;
  name: string;
  kind: 'PERSONAL' | 'SHARED';
  canWriteRecords?: boolean;
}

export interface RoleOption {
  code: string;
  name: string;
}

export interface WorkspaceMember {
  id: string;
  displayName: string;
  owner: boolean;
  role: string | null;
}

function workspacePath(id: string) {
  return '/workspaces/' + encodeURIComponent(id);
}

export async function listWorkspaces(): Promise<Workspace[]> {
  const response = await request('/workspaces');
  requireStatus(response, 200);
  return response.json() as Promise<Workspace[]>;
}

export async function createWorkspace(name: string): Promise<Workspace> {
  const response = await mutate('/workspaces', { name }, 201);
  return response.json() as Promise<Workspace>;
}

export async function listMembers(id: string): Promise<WorkspaceMember[] | null> {
  const response = await request(workspacePath(id) + '/members');
  if (response.status === 404) {
    return null;
  }
  requireStatus(response, 200);
  return response.json() as Promise<WorkspaceMember[]>;
}

export async function listMemberRoles(id: string): Promise<RoleOption[]> {
  const response = await request(workspacePath(id) + '/member-roles');
  requireStatus(response, 200);
  return response.json() as Promise<RoleOption[]>;
}

export async function setMemberRole(id: string, userId: string, role: string): Promise<void> {
  await mutate(workspacePath(id) + '/members/' + encodeURIComponent(userId), { role }, 204, 'PUT');
}

export async function removeMember(id: string, userId: string): Promise<void> {
  await mutate(workspacePath(id) + '/members/' + encodeURIComponent(userId), null, 204, 'DELETE');
}

export function workspaceError(error: unknown, fallback: string) {
  if (error instanceof ApiError) {
    if (error.status === 401) return 'Your session ended. Sign in again.';
    if (error.status === 403) return 'You do not have permission to make this change.';
    if (error.status === 404) return 'The workspace or user is no longer available.';
  }
  return fallback;
}
