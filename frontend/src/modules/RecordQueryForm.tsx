import { useState } from 'react';
import type { Definition, RecordQuery } from './api';

export function RecordQueryForm({ definition, busy, active, onApply }: {
  definition: Definition;
  busy: boolean;
  active: RecordQuery;
  onApply: (query: RecordQuery) => void;
}) {
  const [search, setSearch] = useState('');
  const [field, setField] = useState('');
  const [value, setValue] = useState('');
  const columns = definition.columns.map((id) => definition.fields.find((item) => item.id === id));
  const selected = columns.find((column) => column?.id === field);
  const searchable = columns.some((column) => column?.type === 'TEXT' || column?.type === 'SINGLE_SELECT');

  return <form className="identity-form my-3" role="search" aria-label="Module records" onSubmit={(event) => {
    event.preventDefault();
    onApply({ search: search.trim(), filter: selected ? { field: selected.id, value } : undefined });
  }}>
    {searchable && <>
      <label htmlFor="record-search">Search records</label>
      <input id="record-search" type="search" maxLength={120} value={search}
        onChange={(event) => setSearch(event.currentTarget.value)} disabled={busy} />
    </>}
    <label htmlFor="record-filter">Filter field</label>
    <select id="record-filter" className="workspace-select" value={field} disabled={busy}
      onChange={(event) => { setField(event.currentTarget.value); setValue(''); }}>
      <option value="">Any value</option>
      {columns.map((column) => column && <option value={column.id} key={column.id}>{column.label}</option>)}
    </select>
    {selected && <>
      <label htmlFor="record-filter-value">Filter value</label>
      {selected.type === 'SINGLE_SELECT'
        ? <select id="record-filter-value" className="workspace-select" value={value} disabled={busy} required
          onChange={(event) => setValue(event.currentTarget.value)}>
          <option value="">Choose a value</option>
          {selected.options?.map((option) => <option key={option}>{option}</option>)}
        </select>
        : <input id="record-filter-value" type={selected.type === 'DATE' ? 'date' : 'text'} value={value} disabled={busy} required
          maxLength={120} inputMode={selected.type === 'INTEGER' ? 'numeric' : undefined}
          pattern={selected.type === 'INTEGER' ? '-?[0-9]+' : undefined}
          onChange={(event) => setValue(event.currentTarget.value)} />}
    </>}
    <div className="flex flex-wrap gap-2">
      <button className="button-secondary" disabled={busy}>{searchable ? 'Search' : 'Apply filter'}</button>
      {(active.search || active.filter) && <button type="button" className="button-secondary" disabled={busy} onClick={() => {
        setSearch('');
        setField('');
        setValue('');
        onApply({ search: '' });
      }}>{active.filter ? 'Clear search and filter' : 'Clear search'}</button>}
    </div>
  </form>;
}
