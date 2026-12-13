import { useId, useState } from 'react';
import { ApiError } from '../api';
import { listLinks, listRecords, recordsPageSize, replaceLink, setLink, type Entry, type Module, type Relationship } from './api';

export function RecordLinks({ workspace, module, modules, source, editable, onClose }: {
  workspace: string; module: Module; modules: Module[]; source: string; editable: boolean; onClose: () => void;
}) {
  const selector = useId();
  const [selected, setSelected] = useState('');
  const relationships = module.definition.relationships ?? [];
  const relationship = relationships.find((item) => item.key === selected);
  const target = modules.find((item) => item.key === relationship?.targetModule);

  return <section className="my-3 rounded-xl border p-3" aria-label="Record links">
    <h5 className="font-medium">Record links</h5>
    <label className="mt-2 block text-sm" htmlFor={selector}>Relationship</label>
    <select className="workspace-select mt-1 w-full" id={selector} value={selected}
      onChange={(event) => setSelected(event.currentTarget.value)}>
      <option value="">Choose a relationship</option>
      {relationships.map((item) => <option key={item.key} value={item.key}>{item.label}</option>)}
    </select>
    {relationship && target && <Targets key={relationship.key} workspace={workspace} module={module.key}
      source={source} editable={editable} relationship={relationship} target={target} />}
    {relationship && !target && <p className="mt-2 text-sm">Refresh modules to load this relationship's target.</p>}
    <button type="button" className="button-secondary mt-3" onClick={onClose}>Close links</button>
  </section>;
}

function Targets({ workspace, module, source, editable, relationship, target }: {
  workspace: string; module: string; source: string; editable: boolean; relationship: Relationship; target: Module;
}) {
  const selector = useId();
  const [linked, setLinked] = useState<Entry[] | null>(null);
  const [choices, setChoices] = useState<Entry[] | null>(null);
  const [choice, setChoice] = useState('');
  const [choicesAfter, setChoicesAfter] = useState<string | undefined>();
  const [linksAfter, setLinksAfter] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const title = target.definition.columns[0];
  const replace = relationship.required &&
    (relationship.cardinality === 'ONE_TO_ONE' || relationship.cardinality === 'MANY_TO_ONE');

  function label(entry: Entry) {
    const value = title && Object.hasOwn(entry.data, title) ? entry.data[title] : null;
    return value == null || value === '' ? entry.id : String(value);
  }

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        setError('This link would exceed the relationship limit.');
      } else if (cause instanceof ApiError && cause.status === 404) {
        setError('A record or relationship is no longer available.');
      } else {
        setError(cause instanceof ApiError && cause.detail ? cause.detail : 'Could not complete the relationship request.');
      }
    } finally {
      setBusy(false);
    }
  }

  async function loadLinks(after?: string) {
    const page = await listLinks(workspace, module, source, relationship.key, after);
    setLinked((previous) => after ? [...(previous ?? []), ...page] : page);
    setLinksAfter(page.length === recordsPageSize ? page.at(-1)?.id : undefined);
  }

  async function loadChoices(after?: string) {
    const page = await listRecords(workspace, target.key, after);
    const visible = page.filter((entry) => entry.id !== source);
    setChoices((previous) => after ? [...(previous ?? []), ...visible] : visible);
    setChoicesAfter(page.length === recordsPageSize ? page.at(-1)?.id : undefined);
  }

  function change(targetId: string, link: boolean) {
    void run(async () => {
      if (link && replace) await replaceLink(workspace, module, source, relationship.key, targetId);
      else await setLink(workspace, module, source, relationship.key, targetId, link);
      if (link) setChoice('');
      setNotice(link ? 'Record linked.' : 'Record unlinked.');
      setLinked(null);
      setLinksAfter(undefined);
      await loadLinks();
    });
  }

  return <div className="mt-3">
    <div className="flex flex-wrap gap-2">
      <button type="button" className="button-secondary" disabled={busy}
        onClick={() => void run(() => loadLinks())}>View linked records</button>
      {editable && <button type="button" className="button-secondary" disabled={busy}
        onClick={() => void run(() => loadChoices())}>Find target records</button>}
    </div>
    {linked?.length === 0 && <p className="mt-2 text-sm">No linked records.</p>}
    {linked && <ul className="mt-2 space-y-2">{linked.map((entry) => (
      <li key={entry.id} className="flex flex-wrap items-center gap-2">
        <span className="break-all text-sm">{label(entry)}</span>
        {editable && (!relationship.required || linked.length > 1 || linksAfter) && (
          <button type="button" className="button-secondary" disabled={busy} onClick={() => change(entry.id, false)}>Unlink</button>
        )}
      </li>
    ))}</ul>}
    {linksAfter && <button type="button" className="button-secondary mt-2" disabled={busy}
      onClick={() => void run(() => loadLinks(linksAfter))}>More linked records</button>}
    {editable && choices && <form className="identity-form mt-3" onSubmit={(event) => {
      event.preventDefault();
      if (choice) change(choice, true);
    }}>
      <label htmlFor={selector}>Target record</label>
      <select id={selector} required className="workspace-select" value={choice} disabled={busy}
        onChange={(event) => setChoice(event.currentTarget.value)}>
        <option value="">Choose a target</option>
        {choices.map((entry) => <option key={entry.id} value={entry.id}>{label(entry)}</option>)}
      </select>
      <button className="button-primary" disabled={busy || !choice}>{replace ? 'Replace linked record' : 'Link record'}</button>
    </form>}
    {choicesAfter && <button type="button" className="button-secondary mt-2" disabled={busy}
      onClick={() => void run(() => loadChoices(choicesAfter))}>More target records</button>}
    {notice && <p className="mt-2 text-sm" aria-live="polite">{notice}</p>}
    {error && <p className="form-error mt-2 text-sm" role="alert">{error}</p>}
  </div>;
}
