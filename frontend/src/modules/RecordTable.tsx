import type { ReactNode } from 'react';
import type { Definition, Entry } from './api';

export function RecordTable({ definition, rows, actions }: {
  definition: Definition; rows: Entry[]; actions?: (row: Entry) => ReactNode;
}) {
  return (
    <div className="my-3 overflow-x-auto">
      <table className="w-full border-collapse text-left text-sm">
        <thead><tr className="border-b">
          {definition.columns.map((key) => <th key={key} scope="col" className="p-2">
            {definition.fields.find((field) => field.id === key)?.label ?? key}
          </th>)}
          {actions && <th scope="col" className="p-2">Actions</th>}
        </tr></thead>
        <tbody>{rows.map((row) => <tr className="border-b" key={row.id}>
          {definition.columns.map((key) => <td key={key} className="p-2 break-words">{Object.hasOwn(row.data, key) ? row.data[key] ?? '—' : '—'}</td>)}
          {actions && <td className="p-2">{actions(row)}</td>}
        </tr>)}</tbody>
      </table>
    </div>
  );
}
