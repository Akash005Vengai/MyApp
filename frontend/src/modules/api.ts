import { mutate, request, requireStatus } from '../api';

export const fieldTypes = ['TEXT', 'DATE', 'INTEGER', 'SINGLE_SELECT'] as const;
export type FieldType = typeof fieldTypes[number];
export const fieldTypeLabels: Record<FieldType, string> = {
  TEXT: 'Text', DATE: 'Date', INTEGER: 'Whole number', SINGLE_SELECT: 'Select',
};
export interface Field { id: string; label: string; type: FieldType; required: boolean; options?: string[] | null; ownerOnly?: boolean }
export interface ModuleDependency { moduleKey: string; fieldId: string; type: FieldType }
export const relationshipCardinalities = ['ONE_TO_ONE', 'ONE_TO_MANY', 'MANY_TO_ONE', 'MANY_TO_MANY'] as const;
export type Cardinality = typeof relationshipCardinalities[number];
export interface Relationship { key: string; label: string; targetModule: string; cardinality: Cardinality; required?: boolean; hierarchical?: boolean }
export interface ModuleNavigation { label?: string | null; order?: number; hidden?: boolean }
export interface Definition {
  name: string; fields: Field[]; form: string[]; columns: string[];
  dependencies?: ModuleDependency[]; relationships?: Relationship[];
  ownerOnlyRecords?: boolean; navigation?: ModuleNavigation;
}
export interface Module { id: string; key: string; version: number; revision: number; definition: Definition }
export interface DraftComparison { draft: Module; published: Module | null }
export type Values = Record<string, string | number | null>;
export interface Entry { id: string; ownerId?: string; schemaVersion: number; revision: number; data: Values }
export const recordsPageSize = 20;
export interface RecordQuery { search: string; filter?: { field: string; value: string } }

function modulesPath(workspace: string) {
  return '/workspaces/' + encodeURIComponent(workspace) + '/modules';
}
function recordsPath(workspace: string, key: string) {
  return modulesPath(workspace) + '/' + encodeURIComponent(key) + '/records';
}
function adminPath(key: string) {
  return '/admin/modules/' + encodeURIComponent(key);
}

export function configurationDownloadUrl(key: string): string {
  return '/api/v1' + adminPath(key) + '/configuration';
}

export async function previewConfigurationImport(key: string, file: File): Promise<Definition> {
  const response = await mutate(adminPath(key) + '/configuration/import-preview', file, 200);
  return response.json() as Promise<Definition>;
}

export async function listModules(workspace: string): Promise<Module[]> {
  const response = await request(modulesPath(workspace));
  requireStatus(response, 200);
  return response.json() as Promise<Module[]>;
}
export async function getDraft(key: string): Promise<Module | null> {
  const response = await request(adminPath(key) + '/draft');
  if (response.status === 404) return null;
  requireStatus(response, 200);
  return response.json() as Promise<Module>;
}

export async function compareDraft(key: string): Promise<DraftComparison | null> {
  const response = await request(adminPath(key) + '/draft/comparison');
  if (response.status === 404) return null;
  requireStatus(response, 200);
  return response.json() as Promise<DraftComparison>;
}
export async function saveDraft(key: string, definition: Definition, draft: Module | null): Promise<Module> {
  const response = await mutate(adminPath(key) + '/draft', {
    definition, ...(draft ? { version: draft.version, revision: draft.revision } : {}),
  }, 200, 'PUT');
  return response.json() as Promise<Module>;
}
export async function listRecords(workspace: string, key: string, after?: string, archived = false, query?: RecordQuery): Promise<Entry[]> {
  const parameters = new URLSearchParams({ limit: String(recordsPageSize) });
  if (after) parameters.set('after', after);
  if (archived) parameters.set('archived', 'true');
  if (query?.search) parameters.set('q', query.search);
  if (query?.filter) {
    parameters.set('field', query.filter.field);
    parameters.set('value', query.filter.value);
  }
  const response = await request(recordsPath(workspace, key) + '?' + parameters);
  requireStatus(response, 200);
  return response.json() as Promise<Entry[]>;
}
export async function saveRecord(workspace: string, key: string, data: Values, entry?: Entry, links?: Record<string, string[]>): Promise<Entry> {
  const path = recordsPath(workspace, key);
  const response = entry
    ? await mutate(path + '/' + encodeURIComponent(entry.id), { data, revision: entry.revision }, 200, 'PUT')
    : await mutate(path, links && Object.keys(links).length ? { data, links } : { data }, 201);
  return response.json() as Promise<Entry>;
}
export async function archiveRecord(workspace: string, key: string, entry: Entry): Promise<void> {
  await mutate(recordsPath(workspace, key) + '/' + encodeURIComponent(entry.id) + '/archive',
    { revision: entry.revision }, 204);
}

export async function restoreRecord(workspace: string, key: string, entry: Entry, links: Record<string, string[]>): Promise<void> {
  await mutate(recordsPath(workspace, key) + '/' + encodeURIComponent(entry.id) + '/restore',
    { revision: entry.revision, ...(Object.keys(links).length ? { links } : {}) }, 200);
}

function relationshipPath(workspace: string, module: string, source: string, key: string) {
  return recordsPath(workspace, module) + '/' + encodeURIComponent(source) + '/relationships/' + encodeURIComponent(key);
}

export async function listLinks(workspace: string, module: string, source: string, key: string, after?: string): Promise<Entry[]> {
  const query = after ? '?after=' + encodeURIComponent(after) : '';
  const response = await request(relationshipPath(workspace, module, source, key) + query);
  requireStatus(response, 200);
  return response.json() as Promise<Entry[]>;
}

export async function setLink(workspace: string, module: string, source: string, key: string,
                              target: string, linked: boolean): Promise<void> {
  await mutate(relationshipPath(workspace, module, source, key) + '/' + encodeURIComponent(target),
    null, 204, linked ? 'PUT' : 'DELETE');
}

export async function replaceLink(workspace: string, module: string, source: string, key: string,
                                  targetId: string): Promise<void> {
  await mutate(relationshipPath(workspace, module, source, key), { targetId }, 204, 'PUT');
}
