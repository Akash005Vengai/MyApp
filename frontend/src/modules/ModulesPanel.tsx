import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import {
  archiveRecord, listModules, listRecords, recordsPageSize, restoreRecord, saveRecord,
  type Entry, type Module, type RecordQuery, type Relationship,
} from './api';
import { readValues, RecordFields } from './RecordFields';
import { RecordTable } from './RecordTable';
import { RecordLinks } from './RecordLinks';
import { RequiredLinkField } from './RequiredLinkField';
import { RecordQueryForm } from './RecordQueryForm';

function message(cause: unknown) {
  if (cause instanceof ApiError) {
    if (cause.status === 409) return 'This record changed. Refresh records before trying again.';
    if (cause.status === 422) return cause.detail || 'One or more values do not match the published form.';
    if (cause.status === 403) return 'You do not have permission to change records in this workspace.';
    if (cause.status === 404) return 'This record or module is no longer available.';
  }
  return 'Could not complete the request. Try again.';
}

interface WorkspaceContext {
  workspace: string;
  userId: string;
  personal: boolean;
  writable: boolean;
}

function selectedLinks(form: HTMLFormElement, required: Relationship[]) {
  const values = new FormData(form);
  const links: Record<string, string[]> = {};
  for (const relationship of required) {
    const selected = values.get('relationship:' + relationship.key);
    if (typeof selected !== 'string' || !selected) {
      throw new Error('Select a target for ' + relationship.label + '.');
    }
    links[relationship.key] = [selected];
  }
  return links;
}

export function ModulesPanel({ workspaceLabel, ...context }: WorkspaceContext & { workspaceLabel: string }) {
  const preferenceKey = `lifeos.default-module.${context.userId}.${context.workspace}`;
  const [modules, setModules] = useState<Module[] | null>(null);
  const [preferred, setPreferred] = useState(() => {
    try { return localStorage.getItem(preferenceKey) ?? ''; } catch { return ''; }
  });
  const [selection, setSelection] = useState(preferred);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const visible = modules?.filter((item) => !item.definition.navigation?.hidden).sort((left, right) =>
    (left.definition.navigation?.order ?? 100) - (right.definition.navigation?.order ?? 100) || left.key.localeCompare(right.key));
  const module = visible?.find((item) => item.key === selection);

  function updatePreference(key: string) {
    setError('');
    try {
      if (key) localStorage.setItem(preferenceKey, key);
      else localStorage.removeItem(preferenceKey);
      setPreferred(key);
    } catch {
      setError('Could not save your module preference on this device.');
    }
  }

  async function load() {
    setBusy(true);
    setError('');
    try {
      setModules(await listModules(context.workspace));
    } catch (cause) {
      setError(message(cause));
    } finally {
      setBusy(false);
    }
  }

  return <section className="mt-8" aria-labelledby="modules-heading">
    <h3 id="modules-heading" className="text-lg font-semibold">Modules</h3>
    <p className="mt-1 text-sm">{workspaceLabel}</p>
    <button type="button" className="button-secondary mt-2" disabled={busy} onClick={() => void load()}>
      {modules ? 'Refresh modules' : 'View modules'}
    </button>
    {visible?.length === 0 && <p className="mt-2 text-sm">No modules are available in the picker.</p>}
    {modules && visible && visible.length > 0 && <>
      <label className="mt-3 block text-sm" htmlFor="published-module">Module</label>
      <select id="published-module" className="workspace-select w-full" value={module?.key ?? ''}
        onChange={(event) => setSelection(event.currentTarget.value)}>
        <option value="">Choose a module</option>
        {visible.map((item) => <option value={item.key} key={item.key}>{item.definition.navigation?.label ?? item.definition.name}</option>)}
      </select>
      {module && <label className="mt-2 block text-sm"><input type="checkbox" checked={preferred === module.key}
        onChange={(event) => updatePreference(event.currentTarget.checked ? module.key : '')} /> Remember this module on this device</label>}
      {module && <Records key={module.key + ':' + module.version} {...context} module={module} modules={modules} />}
    </>}
    {error && <p className="form-error mt-2" role="alert">{error}</p>}
  </section>;
}

function Records({ workspace, userId, personal, writable, module, modules }:
                 WorkspaceContext & { module: Module; modules: Module[] }) {
  const [rows, setRows] = useState<Entry[] | null>(null);
  const [showArchived, setShowArchived] = useState(false);
  const [cursor, setCursor] = useState<string | undefined>();
  const [query, setQuery] = useState<RecordQuery>({ search: '' });
  const [editor, setEditor] = useState<Entry | 'new' | null>(null);
  const [links, setLinks] = useState<Entry | null>(null);
  const [archive, setArchive] = useState<Entry | null>(null);
  const [restoring, setRestoring] = useState<Entry | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const required = module.definition.relationships?.filter((relation) => relation.required) ?? [];
  const filtered = Boolean(query.search || query.filter);
  const mayEdit = (entry: Entry) => writable && (personal || entry.ownerId === userId);
  const existing = editor === null || editor === 'new' ? undefined : editor;

  async function run(action: () => Promise<void>) {
    setError('');
    setNotice('');
    setBusy(true);
    try {
      await action();
    } catch (cause) {
      setError(message(cause));
    } finally {
      setBusy(false);
    }
  }

  async function load(after?: string, archived = showArchived, nextQuery = query) {
    const next = await listRecords(workspace, module.key, after, archived, nextQuery);
    setRows((previous) => after ? [...(previous ?? []), ...next.filter((entry) => !previous?.some((row) => row.id === entry.id))] : next);
    setCursor(next.length === recordsPageSize ? next.at(-1)?.id : undefined);
    setShowArchived(archived);
    setQuery(nextQuery);
  }

  function openRecords(archived: boolean, nextQuery = query) {
    void run(async () => {
      await load(undefined, archived, nextQuery);
      setEditor(null);
      setLinks(null);
      setArchive(null);
      setRestoring(null);
    });
  }

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    let data;
    let initialLinks;
    try {
      data = readValues(module.definition, event.currentTarget, existing?.data);
      initialLinks = existing ? {} : selectedLinks(event.currentTarget, required);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Check the record values.');
      return;
    }
    void run(async () => {
      const saved = await saveRecord(workspace, module.key, data, existing, initialLinks);
      setEditor(null);
      setNotice('Record saved.');
      if (filtered) {
        setRows(null);
        setCursor(undefined);
        await load();
        return;
      }
      setRows((previous) => existing
        ? previous?.map((row) => row.id === saved.id ? saved : row) ?? null
        : [saved, ...(previous ?? [])]);
    });
  }

  function restore(event: FormEvent<HTMLFormElement>, entry: Entry) {
    event.preventDefault();
    let initialLinks;
    try {
      initialLinks = selectedLinks(event.currentTarget, required);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Check the selected links.');
      return;
    }
    void run(async () => {
      await restoreRecord(workspace, module.key, entry, initialLinks);
      setRows((previous) => previous?.filter((row) => row.id !== entry.id) ?? null);
      setRestoring(null);
      setNotice('Record restored.');
    });
  }

  const requiredTargets = required.map((relationship) => <RequiredLinkField key={relationship.key} workspace={workspace}
    relationship={relationship} module={modules.find((item) => item.key === relationship.targetModule)} />);

  return <div className="mt-4">
    <h4 className="font-semibold">{module.definition.name}</h4>
    <RecordQueryForm definition={module.definition} busy={busy} active={query} onApply={(next) => openRecords(showArchived, next)} />
    <div className="my-2 flex flex-wrap gap-2">
      <button type="button" className="button-secondary" disabled={busy}
        onClick={() => showArchived ? openRecords(true) : void run(() => load())}>
        {showArchived ? 'Refresh archived records' : rows ? 'Refresh records' : 'View records'}
      </button>
      {writable && <button type="button" className="button-secondary" disabled={busy}
        onClick={() => openRecords(!showArchived)}>{showArchived ? 'View active records' : 'View archived records'}</button>}
      {writable && !showArchived && <button type="button" className="button-primary" disabled={busy}
        onClick={() => { setArchive(null); setLinks(null); setEditor('new'); }}>New record</button>}
    </div>
    {editor && <form key={existing?.id ?? 'new'} className="identity-form" onSubmit={save}>
      <RecordFields definition={module.definition} values={existing?.data} disabled={busy} />
      {!existing && requiredTargets}
      <button className="button-primary" disabled={busy}>Save record</button>
      <button type="button" className="button-secondary" disabled={busy} onClick={() => setEditor(null)}>Cancel edit</button>
    </form>}
    {links && <RecordLinks key={links.id} workspace={workspace} module={module}
      modules={modules} source={links.id} editable={mayEdit(links)} onClose={() => setLinks(null)} />}
    {archive && <div className="my-3" role="group" aria-label="Archive confirmation">
      <p className="text-sm">Archive this record and remove its links?</p>
      <button type="button" className="button-secondary" disabled={busy} onClick={() => void run(async () => {
        await archiveRecord(workspace, module.key, archive);
        setRows((previous) => previous?.filter((row) => row.id !== archive.id) ?? null);
        setArchive(null);
        setNotice('Record archived.');
      })}>Confirm archive</button>
      <button type="button" className="button-secondary ml-2" disabled={busy} onClick={() => setArchive(null)}>Cancel</button>
    </div>}
    {restoring && <form key={restoring.id} className="identity-form my-3" aria-label="Restore record"
      onSubmit={(event) => restore(event, restoring)}>
      {requiredTargets}
      <button className="button-primary" disabled={busy}>Confirm restore</button>
      <button type="button" className="button-secondary" disabled={busy} onClick={() => setRestoring(null)}>Cancel</button>
    </form>}
    <p className="text-sm [overflow-wrap:anywhere]" role="status">
      {rows && filtered && (rows.length || cursor
        ? (query.search ? `Search results for “${query.search}”` : 'Filtered records')
        : (query.search && !query.filter ? `No records match “${query.search}”.` : 'No records match these filters.'))}
    </p>
    {!filtered && rows?.length === 0 && <p className="text-sm">{showArchived ? 'No archived records.' : 'No active records.'}</p>}
    {rows && rows.length > 0 && <RecordTable definition={module.definition} rows={rows} actions={(row) => (
      showArchived ? (
        <button type="button" className="button-secondary" disabled={busy} onClick={() => setRestoring(row)}>Restore</button>
      ) : <div className="flex flex-wrap gap-2">
        {mayEdit(row) && <>
          <button type="button" className="button-secondary" disabled={busy}
            onClick={() => { setArchive(null); setLinks(null); setEditor(row); }}>Edit</button>
          <button type="button" className="button-secondary" disabled={busy}
            onClick={() => { setEditor(null); setLinks(null); setArchive(row); }}>Archive</button>
        </>}
        {Boolean(module.definition.relationships?.length) && <button type="button" className="button-secondary" disabled={busy}
          onClick={() => { setEditor(null); setArchive(null); setLinks(row); }}>Record links</button>}
      </div>
    )} />}
    {cursor && <button type="button" className="button-secondary" disabled={busy}
      onClick={() => void run(() => load(cursor))}>More records</button>}
    {error && <p className="form-error my-2" role="alert">{error}</p>}
    {notice && <p className="my-2" aria-live="polite">{notice}</p>}
  </div>;
}
