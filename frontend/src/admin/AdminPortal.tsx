import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { FeedbackPanel } from '../feedback/FeedbackPanel';
import { issueInvitation, type Invitation, type Profile } from '../identity/api';
import { ModuleStudio } from '../modules/ModuleStudio';
import { ReleasesPanel } from '../modules/ReleasesPanel';
import { AccountsPanel } from './AccountsPanel';
import { RolesPanel } from './RolesPanel';
import { listRoleCatalog, type RoleCatalog } from './rolesApi';

export function AdminPortal({ profile, disabled }: { profile: Profile; disabled: boolean }) {
  const [catalog, setCatalog] = useState<RoleCatalog | null>(null);

  return (
    <>
      {profile.canConfigureModules && (
        <ModuleStudio workspace={profile.personalWorkspaceId} />
      )}
      {(profile.canConfigureModules || profile.canApproveReleases || profile.canPublishModules) && (
        <ReleasesPanel canApprove={profile.canApproveReleases} canApply={profile.canPublishModules} />
      )}
      {profile.canReviewFeedback && <FeedbackPanel review />}
      {profile.canManageRoles && <RolesPanel catalog={catalog} onCatalog={setCatalog} disabled={disabled} />}
      {profile.canManageUsers && (
        <AccountsPanel userId={profile.id} canManageRoles={profile.canManageRoles} disabled={disabled}
          customRoles={catalog?.roles.filter((role) => role.scope === 'GLOBAL') ?? []}
          refreshRoles={async () => setCatalog(await listRoleCatalog())} />
      )}
      {profile.canInvite && <Invitations disabled={disabled} />}
    </>
  );
}

function Invitations({ disabled }: { disabled: boolean }) {
  const [invitation, setInvitation] = useState<Invitation | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || disabled) return;
    const form = event.currentTarget;
    const email = String(new FormData(form).get('email') ?? '').trim();
    setInvitation(null);
    setError('');
    setBusy(true);
    try {
      setInvitation(await issueInvitation(email));
      form.reset();
    } catch (cause) {
      setError(cause instanceof ApiError && cause.status === 400
        ? 'Enter a valid email address.'
        : cause instanceof ApiError && cause.status === 403
          ? 'You do not have permission to issue invitations.'
          : 'Could not create an invitation. Try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="identity-form mt-8 border-t pt-6" onSubmit={(event) => void submit(event)}>
      <h3 className="text-lg font-semibold">Invite someone</h3>
      <label htmlFor="invite-email">Recipient email</label>
      <input autoComplete="off" id="invite-email" name="email" type="email" required maxLength={254}
        disabled={disabled || busy} />
      <button className="button-primary" disabled={disabled || busy}>Create invitation</button>
      {invitation && (
        <div className="mt-2">
          <label htmlFor="issued-token">Invitation code</label>
          <input id="issued-token" className="mt-2 w-full font-mono" readOnly value={invitation.token}
            onFocus={(event) => event.currentTarget.select()} />
          <p className="mt-2 text-sm">Share privately before {new Date(invitation.expiresAt).toLocaleString()}.</p>
        </div>
      )}
      {error && <p className="form-error text-sm" role="alert">{error}</p>}
    </form>
  );
}
