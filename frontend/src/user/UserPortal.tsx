import { useState } from 'react';
import { FeedbackPanel } from '../feedback/FeedbackPanel';
import { LedgerPanel } from '../finance/LedgerPanel';
import { SessionPanel } from '../identity/SessionPanel';
import type { Profile } from '../identity/api';
import { ModulesPanel } from '../modules/ModulesPanel';
import type { Workspace } from '../workspace/api';
import { WorkspacePanel } from '../workspace/WorkspacePanel';

export function UserPortal({ profile, disabled, onEndAll }: {
  profile: Profile;
  disabled: boolean;
  onEndAll: () => void;
}) {
  const [workspace, setWorkspace] = useState<Workspace>({
    id: profile.personalWorkspaceId, name: 'Personal', kind: 'PERSONAL', canWriteRecords: true,
  });

  return (
    <>
      <ModulesPanel key={workspace.id} workspace={workspace.id} workspaceLabel={workspace.name}
        userId={profile.id} personal={workspace.kind === 'PERSONAL'}
        writable={workspace.kind === 'PERSONAL' || workspace.canWriteRecords === true} />
      <LedgerPanel key={profile.id} disabled={disabled} />
      <FeedbackPanel />
      <WorkspacePanel userId={profile.id} disabled={disabled} onOpen={setWorkspace} />
      <SessionPanel disabled={disabled} onEndAll={onEndAll} />
    </>
  );
}
