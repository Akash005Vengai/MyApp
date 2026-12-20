import type { Profile } from './identity/api';

export type Portal = 'user' | 'admin';

export const userPortalPath = '/app';
export const adminPortalPath = '/admin';

export function portalFor(path: string): Portal | null {
  const normalized = path.replace(/\/+$/, '') || '/';
  if (normalized === '/' || normalized === userPortalPath) return 'user';
  if (normalized === adminPortalPath) return 'admin';
  return null;
}

export function canOpenAdmin(profile: Profile): boolean {
  return Boolean(profile.canInvite || profile.canConfigureModules
    || profile.canManageUsers || profile.canManageRoles || profile.canReviewFeedback
    || profile.canApproveReleases || profile.canPublishModules);
}
