import { mutate, request, requireStatus } from '../api';

export interface Profile {
  id: string;
  displayName: string;
  personalWorkspaceId: string;
  canInvite: boolean;
  canManageUsers: boolean;
  canManageRoles: boolean;
  canConfigureModules: boolean;
  canPublishModules: boolean;
  canApproveReleases: boolean;
  canReviewFeedback: boolean;
}

export interface Invitation {
  token: string;
  expiresAt: string;
}

export interface WebSession {
  id: string;
  createdAt: string;
  lastAccessAt: string;
  expiresAt: string;
  current: boolean;
}

export async function currentProfile(signal?: AbortSignal): Promise<Profile | null> {
  const response = await request('/me', { signal });
  if (response.status === 401 || response.status === 403) {
    return null;
  }
  requireStatus(response, 200);
  return response.json() as Promise<Profile>;
}

export async function signIn(email: string, password: string) {
  await mutate('/auth/login', new URLSearchParams({ email, password }), 204);
}

export async function redeemInvitation(token: string, displayName: string, password: string) {
  await mutate('/auth/invitations/redeem', { token, displayName, password }, 201);
}

export async function issueInvitation(email: string): Promise<Invitation> {
  const response = await mutate('/admin/invitations', { email }, 201);
  return response.json() as Promise<Invitation>;
}

export async function signOut() {
  await mutate('/auth/logout', new URLSearchParams(), 204);
}

export async function listSessions(signal?: AbortSignal): Promise<WebSession[]> {
  const response = await request('/me/sessions', { signal });
  requireStatus(response, 200);
  return response.json() as Promise<WebSession[]>;
}

export async function revokeSession(id: string): Promise<void> {
  await mutate('/me/sessions/' + encodeURIComponent(id), null, 204, 'DELETE');
}

export async function resetPassword(token: string, password: string): Promise<void> {
  await mutate('/auth/password/reset', { token, password }, 204);
}

export async function revokeAllSessions(): Promise<void> {
  await mutate('/me/sessions', null, 204, 'DELETE');
}
