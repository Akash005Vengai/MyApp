import { useId } from 'react';
import type { Definition, Values } from './api';

export function readValues(definition: Definition, form: HTMLFormElement, initial: Values = {}): Values {
  const data = new FormData(form);
  const values = { ...initial };
  for (const key of definition.form) {
    const field = definition.fields.find((item) => item.id === key);
    const raw = data.get(key);
    if (!field || typeof raw !== 'string') continue;
    if (raw === '') {
      delete values[key];
    } else if (field.type === 'INTEGER') {
      const number = Number(raw);
      if (!Number.isSafeInteger(number)) throw new Error('Enter a whole number within the supported range for ' + field.label + '.');
      values[key] = number;
    } else {
      values[key] = raw;
    }
  }
  return values;
}

export function RecordFields({ definition, values = {}, disabled = false }: {
  definition: Definition; values?: Values; disabled?: boolean;
}) {
  const prefix = useId();
  return <>{definition.form.map((key) => {
    const field = definition.fields.find((item) => item.id === key);
    if (!field) return null;
    const input = prefix + key;
    const common = { id: input, name: key, required: field.required, disabled, defaultValue: Object.hasOwn(values, key) ? values[key] ?? '' : '' };
    return (
      <div className="identity-form" key={key}>
        <label htmlFor={input}>{field.label}</label>
        {field.type === 'SINGLE_SELECT' ? (
          <select {...common} className="workspace-select">
            <option value="">Select…</option>
            {field.options?.map((option) => <option value={option} key={option}>{option}</option>)}
          </select>
        ) : (
          <input {...common} type={field.type === 'DATE' ? 'date' : field.type === 'INTEGER' ? 'number' : 'text'}
            step={field.type === 'INTEGER' ? 1 : undefined}
            min={field.type === 'INTEGER' ? Number.MIN_SAFE_INTEGER : undefined}
            max={field.type === 'INTEGER' ? Number.MAX_SAFE_INTEGER : undefined}
            maxLength={field.type === 'TEXT' ? 4000 : undefined} />
        )}
      </div>
    );
  })}</>;
}
