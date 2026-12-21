import { fieldTypeLabels, type Definition, type DraftComparison } from './api';

function settings(definition: Definition) {
  const rows = new Map<string, string[]>([
    ['Module name', [definition.name]],
    ['Record visibility', [definition.ownerOnlyRecords ? 'Record owner' : 'Workspace readers']],
    ['Module navigation', [definition.navigation?.label ?? definition.name,
      `Order ${definition.navigation?.order ?? 100}`, definition.navigation?.hidden ? 'Hidden' : 'Visible']],
    ['Form field order', [definition.form.join(', ')]],
    ['Table column order', [definition.columns.join(', ')]],
  ]);
  for (const field of definition.fields) {
    rows.set(`Field · ${field.id}`, [
      field.label, fieldTypeLabels[field.type], field.required ? 'Required' : 'Optional',
      field.ownerOnly ? 'Visible to the record owner' : 'Visible to record readers',
      ...(field.options ?? []).map((option) => `Option · ${option}`),
    ]);
  }
  for (const dependency of definition.dependencies ?? []) {
    rows.set(`Dependency · ${dependency.moduleKey}.${dependency.fieldId}`, [fieldTypeLabels[dependency.type]]);
  }
  for (const relationship of definition.relationships ?? []) {
    rows.set(`Relationship · ${relationship.key}`, [
      relationship.label, `Target module · ${relationship.targetModule}`,
      relationship.cardinality.toLowerCase().replaceAll('_', ' '),
      relationship.required ? 'Required link' : 'Optional link',
      ...(relationship.hierarchical ? ['Parent-child hierarchy'] : []),
    ]);
  }
  return rows;
}

export function DraftComparisonView({ draft, published }: DraftComparison) {
  const before = published ? settings(published.definition) : new Map<string, string[]>();
  const after = settings(draft.definition);
  const changes = [...new Set([...before.keys(), ...after.keys()])].filter((key) => {
    const previous = before.get(key);
    const next = after.get(key);
    return previous?.length !== next?.length || previous?.some((value, index) => value !== next?.[index]);
  });

  return <section className="mt-4 rounded-xl border p-3" aria-labelledby="draft-comparison-heading">
    <h4 id="draft-comparison-heading" className="font-medium">Draft comparison</h4>
    {!published ? <p className="mt-2">This module has no published version yet.</p> : <>
      <p className="mt-1 text-sm">Published version {published.version} and draft version {draft.version}, revision {draft.revision}</p>
      {changes.length === 0 ? <p className="mt-2">No configuration changes.</p> : <dl className="mt-2 divide-y">
        {changes.map((key) => <div className="py-3" key={key}>
          <dt className="font-medium [overflow-wrap:anywhere]">{key}</dt>
          <dd className="mt-1 grid grid-cols-1 gap-2 sm:grid-cols-2">
            {[{ label: 'Published', lines: before.get(key) }, { label: 'Draft', lines: after.get(key) }].map(({ label, lines }) => (
              <div key={label} className="min-w-0 [overflow-wrap:anywhere]">
                <p className="text-sm font-medium">{label}</p>
                {(lines ?? ['Absent']).map((line, index) => <p key={index} className="whitespace-pre-wrap">{line}</p>)}
              </div>
            ))}
          </dd>
        </div>)}
      </dl>}
    </>}
  </section>;
}
