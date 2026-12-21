import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import {
  archiveRecord, listModules, listRecords, recordsPageSize, restoreRecord, saveRecord,
  type Entry, type Module, type Relationship,
} from './api';
import { readValues, RecordFields } from './RecordFields';
import { RecordTable } from './RecordTable';
import { RecordLinks } from './RecordLinks';
import { RequiredLinkField } from './RequiredLinkField';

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
  const [modules, setModules] = useState<Module[] | null>(null);
  const [selection, setSelection] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const module = modules?.find((item) => item.key === selection);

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
    {modules?.length === 0 && <p className="mt-2 text-sm">No modules have been published.</p>}
    {modules && modules.length > 0 && <>
      <label className="mt-3 block text-sm" htmlFor="published-module">Module</label>
      <select id="published-module" className="workspace-select w-full" value={module?.key ?? ''}
        onChange={(event) => setSelection(event.currentTarget.value)}>
        <option value="">Choose a module</option>
        {modules.map((item) => <option value={item.key} key={item.key}>{item.definition.name}</option>)}
      </select>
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
  const [searchInput, setSearchInput] = useState('');
  const [search, setSearch] = useState('');
  const [editor, setEditor] = useState<Entry | 'new' | null>(null);
  const [links, setLinks] = useState<Entry | null>(null);
  const [archive, setArchive] = useState<Entry | null>(null);
  const [restoring, setRestoring] = useState<Entry | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const required = module.definition.relationships?.filter((relation) => relation.required) ?? [];
  const searchable = module.definition.fields.some((field) =>
    (field.type === 'TEXT' || field.type === 'SINGLE_SELECT') && module.definition.columns.includes(field.id));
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

  async function load(after?: string, archived = showArchived, query = search) {
    const next = await listRecords(workspace, module.key, after, archived, query);
    setRows((previous) => after ? [...(previous ?? []), ...next.filter((entry) => !previous?.some((row) => row.id === entry.id))] : next);
    setCursor(next.length === recordsPageSize ? next.at(-1)?.id : undefined);
    setShowArchived(archived);
    setSearch(query);
  }

  function openRecords(archived: boolean, query = search) {
    void run(async () => {
      await load(undefined, archived, query);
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
      if (search) {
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
    {searchable && <form className="identity-form my-3" role="search" aria-label="Module records"
      onSubmit={(event) => { event.preventDefault(); openRecords(showArchived, searchInput.trim()); }}>
      <label htmlFor="record-search">Search records</label>
      <div className="flex flex-wrap gap-2">
        <input id="record-search" className="flex-[1_1_10rem]" type="search" maxLength={120} value={searchInput}
          onChange={(event) => setSearchInput(event.currentTarget.value)} disabled={busy} />
        <button className="button-secondary" disabled={busy}>Search</button>
        {search && <button type="button" className="button-secondary" disabled={busy} onClick={() => {
          setSearchInput('');
          openRecords(showArchived, '');
        }}>Clear search</button>}
      </div>
    </form>}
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
      {rows && search && (rows.length || cursor ? `Search results for “${search}”` : `No records match “${search}”.`)}
    </p>
    {!search && rows?.length === 0 && <p className="text-sm">{showArchived ? 'No archived records.' : 'No active records.'}</p>}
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
