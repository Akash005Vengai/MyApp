import { useRef, useState, type FormEvent } from 'react';
import { ApiError, mutate, request, requireStatus } from '../api';

type Kind = 'INCOME' | 'EXPENSE' | 'TRANSFER';
interface Account { id: string; name: string; currency: string; balance: string }
interface Transaction {
  id: string;
  kind: Kind;
  fromAccountId: string | null;
  toAccountId: string | null;
  currency: string;
  amount: string;
  note: string | null;
  postedAt: string;
}
interface Ledger { accounts: Account[]; recentTransactions: Transaction[] }

const labels: Record<Kind, string> = { INCOME: 'Income', EXPENSE: 'Expense', TRANSFER: 'Transfer' };
const date = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });

export function LedgerPanel({ disabled }: { disabled: boolean }) {
  const [ledger, setLedger] = useState<Ledger | null>(null);
  const [kind, setKind] = useState<Kind>('INCOME');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const pending = useRef<Partial<Record<'accounts' | 'transactions', { values: string; id: string }>>>({});
  const blocked = busy || disabled;

  async function load() {
    const response = await request('/finance/ledger');
    requireStatus(response, 200);
    setLedger(await response.json() as Ledger);
  }

  async function run(action: () => Promise<void>) {
    if (blocked) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (cause) {
      setError(cause instanceof ApiError && cause.status === 422 && cause.detail ? cause.detail
        : cause instanceof ApiError && cause.status === 404 ? 'The ledger or selected account is unavailable.'
          : cause instanceof ApiError && cause.status === 409 ? 'That request changed. Refresh the ledger before retrying.'
            : 'Could not complete the ledger request. Try again.');
    } finally {
      setBusy(false);
    }
  }

  function submit(form: HTMLFormElement, resource: 'accounts' | 'transactions', values: object, success: string) {
    void run(async () => {
      const serialized = JSON.stringify(values);
      const previous = pending.current[resource];
      const id = previous?.values === serialized ? previous.id : crypto.randomUUID();
      pending.current[resource] = { values: serialized, id };
      await mutate('/finance/' + resource, { ...values, requestId: id }, 201);
      delete pending.current[resource];
      form.reset();
      setNotice(success);
      await load();
    });
  }

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = new FormData(form);
    submit(form, 'accounts', {
      name: String(values.get('name') ?? '').trim(), currency: String(values.get('currency') ?? '').trim().toUpperCase(),
    }, 'Account created.');
  }

  function post(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = new FormData(form);
    submit(form, 'transactions', {
      kind, fromAccountId: values.get('from') || null, toAccountId: values.get('to') || null,
      amount: String(values.get('amount') ?? '').trim(), note: String(values.get('note') ?? '').trim() || null,
    }, 'Transaction posted.');
  }

  const accounts = ledger?.accounts ?? [];
  const accountLabels = new Map(accounts.map((account) => [account.id, account.name]));
  const accountOptions = accounts.map((account) => <option value={account.id} key={account.id}>
    {account.name} ({account.currency})
  </option>);

  return <section className="mt-8" aria-labelledby="ledger-heading">
    <h3 id="ledger-heading" className="text-lg font-semibold">Personal ledger</h3>
    <button className="button-secondary mt-2" type="button" disabled={blocked} onClick={() => void run(load)}>
      {ledger ? 'Refresh ledger' : 'Open ledger'}
    </button>
    {ledger && <>
      <h4 className="mt-4 font-medium">Accounts</h4>
      {accounts.length === 0 ? <p className="mt-1">Create an account to start posting transactions.</p> :
        <dl className="mt-1 divide-y">
          {accounts.map((account) => <div className="flex flex-wrap justify-between gap-x-4 py-2" key={account.id}>
            <dt className="min-w-0 [overflow-wrap:anywhere]">{account.name}</dt>
            <dd className="tabular-nums">{account.currency} {account.balance}</dd>
          </div>)}
        </dl>}
      <details className="mt-3 border-t pt-3" open={accounts.length === 0 || undefined}>
        <summary className="cursor-pointer font-medium">Add an account</summary>
        <form className="identity-form mt-3" onSubmit={create}>
          <label htmlFor="ledger-account-name">Account name</label>
          <input id="ledger-account-name" name="name" maxLength={120} required disabled={blocked} />
          <label htmlFor="ledger-currency">Currency code</label>
          <input id="ledger-currency" name="currency" defaultValue="INR" maxLength={3} pattern="[A-Za-z]{3}"
            autoCapitalize="characters" required disabled={blocked} />
          <button className="button-secondary" disabled={blocked}>Create account</button>
        </form>
      </details>
      {accounts.length > 0 && <details className="mt-4 border-t pt-3">
        <summary className="cursor-pointer font-medium">Post a transaction</summary>
        <form className="identity-form mt-3" onSubmit={post}>
          <label htmlFor="ledger-kind">Transaction type</label>
          <select id="ledger-kind" className="workspace-select" value={kind} disabled={blocked}
            onChange={(event) => setKind(event.currentTarget.value as Kind)}>
            <option value="INCOME">Income</option>
            <option value="EXPENSE">Expense</option>
            {accounts.length > 1 && <option value="TRANSFER">Transfer</option>}
          </select>
          {kind !== 'INCOME' && <>
            <label htmlFor="ledger-from">From account</label>
            <select id="ledger-from" className="workspace-select" name="from" required disabled={blocked}>
              <option value="">Choose an account</option>
              {accountOptions}
            </select>
          </>}
          {kind !== 'EXPENSE' && <>
            <label htmlFor="ledger-to">To account</label>
            <select id="ledger-to" className="workspace-select" name="to" required disabled={blocked}>
              <option value="">Choose an account</option>
              {accountOptions}
            </select>
          </>}
          <label htmlFor="ledger-amount">Amount</label>
          <input id="ledger-amount" name="amount" inputMode="decimal" maxLength={20} pattern="[0-9]+(\.[0-9]+)?" required disabled={blocked} />
          <label htmlFor="ledger-note">Note (optional)</label>
          <input id="ledger-note" name="note" maxLength={200} disabled={blocked} />
          <button className="button-primary" disabled={blocked}>Post transaction</button>
        </form>
      </details>}
    </>}
    {error && <p className="form-error mt-3" role="alert">{error}</p>}
    <p className="mt-2" role="status">{notice}</p>
    {ledger && <>
      <h4 className="mt-4 font-medium">Recent transactions</h4>
      {ledger.recentTransactions.length === 0 ? <p className="mt-1">No transactions yet.</p> :
        <ul className="mt-1 divide-y">
          {ledger.recentTransactions.map((item) => <li className="py-2 [overflow-wrap:anywhere]" key={item.id}>
            <div className="flex flex-wrap justify-between gap-x-4">
              <span>{labels[item.kind]}</span>
              <span className="tabular-nums">{item.currency} {item.amount}</span>
            </div>
            <p className="text-sm">{[
              item.fromAccountId && accountLabels.get(item.fromAccountId),
              item.toAccountId && accountLabels.get(item.toAccountId),
            ].filter(Boolean).join(' → ')} · {date.format(new Date(item.postedAt))}</p>
            {item.note && <p className="text-sm">{item.note}</p>}
          </li>)}
        </ul>}
    </>}
  </section>;
}
