import { mutate, request, requireStatus } from '../api';
import type { Definition } from './api';

type Kind = 'PUBLISH' | 'ROLLBACK';
export type Decision = 'APPROVED' | 'CHANGES_REQUESTED';
type State = 'IN_REVIEW' | Decision | 'PUBLISHED';

export interface PublishedVersion { version: number; revision: number }

export interface Release {
  id: string;
  kind: Kind;
  state: State;
  targetVersion: number;
  targetRevision: number;
  reviewComment: string | null;
  soloApproval: boolean;
  definition: Definition;
  batchId?: string | null;
}

export interface ReleaseOverview {
  activeVersion: number | null;
  publishedVersions: PublishedVersion[];
  releases: Release[];
}

function path(key: string) {
  return '/admin/modules/' + encodeURIComponent(key) + '/releases';
}

export async function listReleases(key: string): Promise<ReleaseOverview> {
  const response = await request(path(key));
  requireStatus(response, 200);
  return response.json() as Promise<ReleaseOverview>;
}

export async function submitRelease(key: string, kind: Kind, candidate: PublishedVersion): Promise<void> {
  await mutate(path(key), { kind, version: candidate.version, revision: candidate.revision }, 201);
}

export async function reviewRelease(key: string, id: string, decision: Decision, comment: string): Promise<void> {
  await mutate(path(key) + '/' + encodeURIComponent(id) + '/review', { decision, comment }, 200);
}

export async function applyRelease(key: string, id: string): Promise<void> {
  await mutate(path(key) + '/' + encodeURIComponent(id) + '/apply', null, 200);
}

export interface AppliedBatch {
  id: string;
  appliedAt: string;
  releases: Array<{ releaseId: string; moduleKey: string; version: number; kind: Kind }>;
}

export async function applyReleaseBatch(batchId: string, releaseIds: string[]): Promise<AppliedBatch> {
  const response = await mutate('/admin/module-release-batches', { batchId, releaseIds }, 200);
  return response.json() as Promise<AppliedBatch>;
}
