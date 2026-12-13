import { useId, useState } from 'react';
import { listRecords, recordsPageSize, type Entry, type Module, type Relationship } from './api';

export function RequiredLinkField({ workspace, relationship, module }: {
  workspace: string; relationship: Relationship; module?: Module;
}) {
  const id = useId();
  const [choices, setChoices] = useState<Entry[]>([]);
  const [cursor, setCursor] = useState<string | undefined>();
  const [loaded, setLoaded] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function load() {
    if (!module) return;
    setBusy(true);
    setFailed(false);
    try {
      const page = await listRecords(workspace, module.key, cursor);
      setChoices((previous) => cursor ? [...previous, ...page] : page);
      setCursor(page.length === recordsPageSize ? page.at(-1)?.id : undefined);
      setLoaded(true);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  const labelKey = module?.definition.columns[0];
  return <>
    <label htmlFor={id}>{relationship.label} (required)</label>
    <select id={id} className="workspace-select" name={'relationship:' + relationship.key} required defaultValue="">
      <option value="">Choose a target</option>
      {choices.map((entry) => <option value={entry.id} key={entry.id}>
        {labelKey && Object.hasOwn(entry.data, labelKey) ? entry.data[labelKey] ?? entry.id : entry.id}
      </option>)}
    </select>
    {module && (!loaded || cursor) && <button className="button-secondary" type="button" disabled={busy}
      onClick={() => void load()}>{loaded ? 'More targets for ' : 'Load targets for '}{relationship.label}</button>}
    {failed && <p role="alert" className="form-error text-sm">Could not load available targets.</p>}
    {loaded && choices.length === 0 && <p className="text-sm">Create a target record before saving this record.</p>}
  </>;
}
