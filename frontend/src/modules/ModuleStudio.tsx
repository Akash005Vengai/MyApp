import { useState, type FormEvent } from 'react';
import trackerTemplate from '../../../packages/configuration-schemas/examples/reading-tracker.json';
import { ApiError } from '../api';
import {
  compareDraft, configurationDownloadUrl, fieldTypeLabels, fieldTypes, getDraft, listModules,
  previewConfigurationImport, relationshipCardinalities, saveDraft, type Definition, type DraftComparison,
  type Entry, type Field, type FieldType, type Module, type ModuleDependency, type ModuleNavigation, type Relationship,
} from './api';
import { DraftComparisonView } from './DraftComparison';
import { readValues, RecordFields } from './RecordFields';
import { RecordTable } from './RecordTable';
import { listReleases, submitRelease } from './releasesApi';

const trackerKey = 'reading_tracker';
const readingTracker = trackerTemplate as Definition;
const empty: Definition = { name: '', fields: [], form: [], columns: [] };
const split = (value: string) => value.split(',').map((part) => part.trim()).filter(Boolean);

export function ModuleStudio({ workspace }: { workspace: string }) {
  const [key, setKey] = useState('');
  const [loadedKey, setLoadedKey] = useState('');
  const [draft, setDraft] = useState<Module | null>(null);
  const [hasSavedConfiguration, setHasSavedConfiguration] = useState(false);
  const [editorRevision, setEditorRevision] = useState(0);
  const [definition, setDefinition] = useState<Definition>(empty);
  const [formOrder, setFormOrder] = useState('');
  const [tableOrder, setTableOrder] = useState('');
  const [dirty, setDirty] = useState(false);
  const [busy, setBusy] = useState(false);
  const [preview, setPreview] = useState<Definition | null>(null);
  const [comparison, setComparison] = useState<DraftComparison | null>(null);
  const [sample, setSample] = useState<Entry | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [configurationFeedback, setConfigurationFeedback] = useState(false);
  const usingTemplate = !loadedKey && preview !== null;

  async function previewTracker() {
    try {
      await listReleases(trackerKey);
      setKey(trackerKey);
      setNotice('Reading Tracker already exists. Open the module to edit it or load reading_tracker in Releases.');
    } catch (cause) {
      if (!(cause instanceof ApiError && cause.status === 404)) throw cause;
      setPreview(readingTracker);
      setSample(null);
    }
  }

  async function run(action: () => Promise<void>, showInConfiguration = false) {
    setBusy(true);
    setError('');
    setNotice('');
    setConfigurationFeedback(showInConfiguration);
    try {
      await action();
    } catch (cause) {
      setError(cause instanceof ApiError && cause.status === 409
        ? 'The draft changed. Reload it before saving.'
        : cause instanceof ApiError && cause.status === 422
          ? cause.detail || 'Check the field layout, dependency IDs and compatibility with the published module.'
          : 'Could not complete the module operation.');
    } finally {
      setBusy(false);
    }
  }

  function load(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const moduleKey = key.trim();
    void run(async () => {
      const version = await getDraft(moduleKey);
      const active = version ? undefined : (await listModules(workspace)).find((module) => module.key === moduleKey);
      const next = version?.definition ?? active?.definition ?? empty;
      setDraft(version);
      setLoadedKey(moduleKey);
      setHasSavedConfiguration(Boolean(version || active));
      replaceEditorDefinition(next);
      setDirty(!version);
    });
  }

  function replaceEditorDefinition(next: Definition) {
    setDefinition(next);
    setFormOrder(next.form.join(', '));
    setTableOrder(next.columns.join(', '));
    setEditorRevision((revision) => revision + 1);
    setPreview(null);
    setComparison(null);
    setSample(null);
  }

  function loadConfiguration(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const file = new FormData(form).get('configuration');
    void run(async () => {
      if (!(file instanceof File) || !file.size || file.size > 512 * 1024) {
        throw new ApiError(422, 'Choose a configuration JSON file of up to 512 KiB.');
      }
      const imported = await previewConfigurationImport(loadedKey, file);
      replaceEditorDefinition(imported);
      setDirty(true);
      form.reset();
      setNotice('Configuration loaded. Review the fields and save the draft.');
    }, true);
  }

  async function showComparison(saved: Module) {
    setComparison(null);
    const next = await compareDraft(saved.key);
    if (!next || next.draft.version !== saved.version || next.draft.revision !== saved.revision) {
      setError('The saved draft changed. Open the module again to compare the latest draft.');
      return;
    }
    setComparison(next);
  }

  function update(next: Definition) {
    setDefinition(next);
    setDirty(true);
    setPreview(null);
  }

  function updateField(index: number, patch: Partial<Field>) {
    update({ ...definition, fields: definition.fields.map((field, i) => i === index ? { ...field, ...patch } : field) });
  }

  function updateNavigation(patch: ModuleNavigation) {
    update({ ...definition, navigation: { ...definition.navigation, ...patch } });
  }

  function updateDependency(index: number, patch: Partial<ModuleDependency>) {
    update({ ...definition, dependencies: (definition.dependencies ?? [])
      .map((dependency, i) => i === index ? { ...dependency, ...patch } : dependency) });
  }

  function updateRelationship(index: number, patch: Partial<Relationship>) {
    update({ ...definition, relationships: (definition.relationships ?? [])
      .map((relationship, i) => i === index ? { ...relationship, ...patch } : relationship) });
  }

  function submittedDefinition(): Definition {
    return { ...definition, form: split(formOrder), columns: split(tableOrder) };
  }

  function showPreview() {
    const next = submittedDefinition();
    const ids = new Set(next.fields.map((field) => field.id));
    if (!next.name.trim() || !next.form.length || !next.columns.length
        || [...next.form, ...next.columns].some((field) => !ids.has(field))) {
      setError('Enter a name and valid field IDs for the form and table before previewing.');
      return;
    }
    setError('');
    setSample(null);
    setPreview(next);
  }

  const feedback = <>
    {error && <p className="form-error mt-3" role="alert">{error}</p>}
    {notice && <p className="mt-3" aria-live="polite">{notice}</p>}
  </>;

  return <section className="mt-8" aria-labelledby="module-studio-heading">
    <h3 id="module-studio-heading" className="text-lg font-semibold">Module Studio</h3>
    {!loadedKey && !preview && <div className="mt-3 border-b pb-4">
      <p className="mb-3 text-sm">Start with a book list that tracks titles, reading status, pages and finish dates.</p>
      <button type="button" className="button-secondary" disabled={busy}
        onClick={() => void run(previewTracker)}>Preview Reading Tracker</button>
    </div>}
    {!usingTemplate && <form className="identity-form mt-3" onSubmit={load}>
      <label htmlFor="module-key">Module key</label>
      <input id="module-key" value={key} required maxLength={60} pattern="[a-z][a-z0-9_]{0,59}"
        onChange={(event) => setKey(event.currentTarget.value)} disabled={busy} />
      <button className="button-secondary" disabled={busy}>Open module or start draft</button>
    </form>}
    {loadedKey && <details className="mt-4 border-t pt-3" key={loadedKey}>
      <summary className="cursor-pointer font-medium">Import or export configuration</summary>
      {hasSavedConfiguration && <a className="button-secondary mt-3 inline-block" href={configurationDownloadUrl(loadedKey)}>
        Download saved configuration
      </a>}
      <form className="identity-form mt-3" onSubmit={loadConfiguration}>
        <label htmlFor="configuration-file">Configuration JSON file</label>
        <input id="configuration-file" name="configuration" type="file" accept=".json,application/json" required disabled={busy} />
        {dirty && definition.fields.length > 0 && <p className="text-sm">Loading a file replaces the unsaved values in the editor.</p>}
        <button className="button-secondary" disabled={busy}>Load into editor</button>
      </form>
      {configurationFeedback && feedback}
    </details>}
    {loadedKey && <form key={editorRevision} className="identity-form mt-4 border-t pt-3" onSubmit={(event) => {
      event.preventDefault();
      void run(async () => {
        const saved = await saveDraft(loadedKey, submittedDefinition(), draft);
        setDraft(saved);
        setHasSavedConfiguration(true);
        setDirty(false);
        setComparison(null);
        setNotice('Draft validated and saved.');
      });
    }}>
      <h4 className="font-medium">{loadedKey}{draft ? ' · Draft version ' + draft.version : ''}</h4>
      <label htmlFor="module-name">Module name</label>
      <input id="module-name" value={definition.name} required maxLength={120} disabled={busy}
        onChange={(event) => update({ ...definition, name: event.currentTarget.value })} />
      <label><input type="checkbox" checked={Boolean(definition.ownerOnlyRecords)} disabled={busy}
        onChange={(event) => update({ ...definition, ownerOnlyRecords: event.currentTarget.checked })} /> Show shared workspace records to their owners only</label>
      <fieldset className="identity-form rounded-xl border p-3" disabled={busy}>
        <legend>Module navigation</legend>
        <label htmlFor="module-nav-label">Navigation label</label>
        <input id="module-nav-label" maxLength={120} value={definition.navigation?.label ?? ''}
          placeholder={definition.name || 'Module name'} onChange={(event) => updateNavigation({ label: event.currentTarget.value || null })} />
        <label htmlFor="module-nav-order">Navigation order</label>
        <input id="module-nav-order" type="number" min={0} max={999} value={definition.navigation?.order ?? ''}
          placeholder="100" onChange={(event) => updateNavigation({ order: event.currentTarget.value === '' ? undefined : event.currentTarget.valueAsNumber })} />
        <label><input type="checkbox" checked={Boolean(definition.navigation?.hidden)}
          onChange={(event) => updateNavigation({ hidden: event.currentTarget.checked })} /> Hide from the module picker</label>
      </fieldset>
      {definition.fields.map((field, index) => <fieldset key={index} className="identity-form rounded-xl border p-3" disabled={busy}>
        <legend>Field {index + 1}</legend>
        <label htmlFor={'field-id-' + index}>Field ID</label>
        <input id={'field-id-' + index} value={field.id} required pattern="[a-z][a-z0-9_]{0,59}"
          onChange={(event) => updateField(index, { id: event.currentTarget.value })} />
        <label htmlFor={'field-label-' + index}>Field label</label>
        <input id={'field-label-' + index} value={field.label} required maxLength={120}
          onChange={(event) => updateField(index, { label: event.currentTarget.value })} />
        <label htmlFor={'field-type-' + index}>Field type</label>
        <select id={'field-type-' + index} value={field.type} className="workspace-select"
          onChange={(event) => updateField(index, { type: event.currentTarget.value as FieldType, options: null })}>
          {fieldTypes.map((type) => <option value={type} key={type}>{fieldTypeLabels[type]}</option>)}
        </select>
        {field.type === 'SINGLE_SELECT' && <>
          <label htmlFor={'field-options-' + index}>Options, separated by commas</label>
          <input id={'field-options-' + index} key={field.id} required defaultValue={field.options?.join(', ') ?? ''}
            onChange={(event) => updateField(index, { options: split(event.currentTarget.value) })} />
        </>}
        <label><input type="checkbox" checked={field.required}
          onChange={(event) => updateField(index, { required: event.currentTarget.checked })} /> Required</label>
        <label><input type="checkbox" checked={Boolean(field.ownerOnly)}
          onChange={(event) => updateField(index, { ownerOnly: event.currentTarget.checked })} /> Field values visible to the record owner only</label>
        <button type="button" className="button-secondary"
          onClick={() => update({ ...definition, fields: definition.fields.filter((_, i) => i !== index) })}>Remove field</button>
      </fieldset>)}
      <button type="button" className="button-secondary" disabled={busy || definition.fields.length >= 40}
        onClick={() => update({ ...definition, fields: [...definition.fields, { id: '', label: '', type: 'TEXT', required: false }] })}>
        Add field
      </button>
      <label htmlFor="form-order">Form field IDs, in order</label>
      <input id="form-order" value={formOrder} required disabled={busy} placeholder="title, status"
        onChange={(event) => { setFormOrder(event.currentTarget.value); setDirty(true); setPreview(null); }} />
      <label htmlFor="table-order">Table field IDs, in order</label>
      <input id="table-order" value={tableOrder} required disabled={busy} placeholder="title, status"
        onChange={(event) => { setTableOrder(event.currentTarget.value); setDirty(true); setPreview(null); }} />
      <h4 className="mt-2 font-medium">Module dependencies</h4>
      {(definition.dependencies ?? []).map((dependency, index) => (
        <fieldset key={index} className="identity-form rounded-xl border p-3" disabled={busy}>
          <legend>Dependency {index + 1}</legend>
          <label htmlFor={'dependency-key-' + index}>Target module key</label>
          <input id={'dependency-key-' + index} required value={dependency.moduleKey} pattern="[a-z][a-z0-9_]{0,59}"
            onChange={(event) => updateDependency(index, { moduleKey: event.currentTarget.value })} />
          <label htmlFor={'dependency-field-' + index}>Target field ID</label>
          <input id={'dependency-field-' + index} required value={dependency.fieldId} pattern="[a-z][a-z0-9_]{0,59}"
            onChange={(event) => updateDependency(index, { fieldId: event.currentTarget.value })} />
          <label htmlFor={'dependency-type-' + index}>Required field type</label>
          <select id={'dependency-type-' + index} className="workspace-select" value={dependency.type}
            onChange={(event) => updateDependency(index, { type: event.currentTarget.value as FieldType })}>
            {fieldTypes.map((type) => <option value={type} key={type}>{fieldTypeLabels[type]}</option>)}
          </select>
          <button type="button" className="button-secondary" onClick={() => update({
            ...definition, dependencies: definition.dependencies?.filter((_, i) => i !== index) ?? [],
          })}>Remove dependency</button>
        </fieldset>
      ))}
      <button type="button" className="button-secondary" disabled={busy || (definition.dependencies?.length ?? 0) >= 40}
        onClick={() => update({ ...definition, dependencies: [
          ...(definition.dependencies ?? []), { moduleKey: '', fieldId: '', type: 'TEXT' },
        ] })}>Add module dependency</button>
      <h4 className="mt-2 font-medium">Record relationships</h4>
      {(definition.relationships ?? []).map((relationship, index) => (
        <fieldset key={index} className="identity-form rounded-xl border p-3" disabled={busy}>
          <legend>Relationship {index + 1}</legend>
          <label htmlFor={'relationship-key-' + index}>Relationship key</label>
          <input id={'relationship-key-' + index} required value={relationship.key} pattern="[a-z][a-z0-9_]{0,59}"
            onChange={(event) => updateRelationship(index, { key: event.currentTarget.value })} />
          <label htmlFor={'relationship-label-' + index}>Relationship label</label>
          <input id={'relationship-label-' + index} required maxLength={120} value={relationship.label}
            onChange={(event) => updateRelationship(index, { label: event.currentTarget.value })} />
          <label htmlFor={'relationship-target-' + index}>Related module key</label>
          <input id={'relationship-target-' + index} required value={relationship.targetModule} readOnly={relationship.hierarchical} pattern="[a-z][a-z0-9_]{0,59}"
            onChange={(event) => updateRelationship(index, { targetModule: event.currentTarget.value })} />
          <label htmlFor={'relationship-cardinality-' + index}>Relationship cardinality</label>
          <select id={'relationship-cardinality-' + index} className="workspace-select" value={relationship.cardinality}
            disabled={relationship.hierarchical}
            onChange={(event) => updateRelationship(index, { cardinality: event.currentTarget.value as Relationship['cardinality'] })}>
            {relationshipCardinalities.map((item) => <option value={item} key={item}>
              {item.toLowerCase().replaceAll('_', ' ')}
            </option>)}
          </select>
          <label><input type="checkbox" checked={Boolean(relationship.required)} disabled={relationship.hierarchical}
            onChange={(event) => updateRelationship(index, { required: event.currentTarget.checked })} /> Required link</label>
          <label><input type="checkbox" checked={Boolean(relationship.hierarchical)}
            onChange={(event) => updateRelationship(index, event.currentTarget.checked
              ? { hierarchical: true, targetModule: loadedKey, cardinality: 'ONE_TO_MANY', required: false }
              : { hierarchical: false })} /> Parent-child hierarchy</label>
          <button type="button" className="button-secondary" onClick={() => update({
            ...definition, relationships: definition.relationships?.filter((_, i) => i !== index) ?? [],
          })}>Remove relationship</button>
        </fieldset>
      ))}
      <button type="button" className="button-secondary" disabled={busy || (definition.relationships?.length ?? 0) >= 40}
        onClick={() => update({ ...definition, relationships: [
          ...(definition.relationships ?? []), { key: '', label: '', targetModule: '', cardinality: 'MANY_TO_MANY' },
        ] })}>Add record relationship</button>
      <button type="button" className="button-secondary" disabled={busy} onClick={showPreview}>Preview module</button>
      <button className="button-primary" disabled={busy}>Validate and save draft</button>
      {draft && !dirty && <button type="button" className="button-secondary" disabled={busy}
        onClick={() => void run(() => showComparison(draft))}>Compare with published version</button>}
      {draft && !dirty && <button type="button" className="button-primary" disabled={busy}
        onClick={() => void run(async () => {
          await submitRelease(loadedKey, 'PUBLISH', draft);
          setNotice('Draft submitted. Open Releases to review and apply it.');
        })}>Submit for review</button>}
    </form>}
    {comparison && !dirty && <DraftComparisonView {...comparison} />}
    {preview && <div className="mt-4 rounded-xl border p-3">
      <h4 className="font-medium">Preview · {preview.name}</h4>
      {usingTemplate && <p className="mt-1 text-sm">Try a sample book. It stays in this preview when you save the draft.</p>}
      <form className="identity-form mt-2" onSubmit={(event) => {
        event.preventDefault();
        try {
          setSample({ id: 'preview', schemaVersion: 0, revision: 0, data: readValues(preview, event.currentTarget) });
        } catch (cause) {
          setError(cause instanceof Error ? cause.message : 'Check the preview values.');
        }
      }}>
        <RecordFields definition={preview} />
        <button className="button-secondary">Preview table row</button>
      </form>
      <RecordTable definition={preview} rows={sample ? [sample] : []} />
    </div>}
    {usingTemplate && <div className="mt-4 flex flex-wrap gap-2">
      {!draft ? <button type="button" className="button-primary" disabled={busy}
        onClick={() => void run(async () => {
          const saved = await saveDraft(trackerKey, readingTracker, null);
          if (saved.version !== 1 || saved.revision !== 0) {
            setPreview(null);
            setKey(trackerKey);
            setNotice('The module changed. Open the saved draft to check it before submitting.');
            return;
          }
          setDraft(saved);
          setNotice('Draft saved. An independent reviewer must approve it before publication.');
        })}>Save as draft</button>
        : <button type="button" className="button-primary" disabled={busy}
          onClick={() => void run(async () => {
            await submitRelease(trackerKey, 'PUBLISH', draft);
            setPreview(null);
            setDraft(null);
            setKey(trackerKey);
            setNotice('Draft submitted. Ask your reviewer to load reading_tracker in Releases.');
          })}>Submit for review</button>}
      <button type="button" className="button-secondary" disabled={busy} onClick={() => {
        if (draft) setKey(trackerKey);
        setPreview(null);
        setDraft(null);
        setError('');
        setNotice(draft ? 'Draft saved. Open the module to edit it.' : '');
      }}>{draft ? 'Close preview' : 'Cancel'}</button>
    </div>}
    {!configurationFeedback && feedback}
  </section>;
}
