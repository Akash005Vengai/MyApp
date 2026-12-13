import { useState, type FormEvent } from 'react';
import { ApiError, mutate, request, requireStatus } from '../api';

type Status = 'SUBMITTED' | 'UNDER_REVIEW' | 'ACCEPTED' | 'REJECTED';
interface Feedback { id: string; title: string; description: string; status: Status; revision: number }
const labels: Record<Status, string> = {
  SUBMITTED: 'Submitted', UNDER_REVIEW: 'Under review', ACCEPTED: 'Accepted', REJECTED: 'Rejected',
};
const pageSize = 20;

export function FeedbackPanel({ review = false }: { review?: boolean }) {
  const [items, setItems] = useState<Feedback[] | null>(null);
  const [cursor, setCursor] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const root = review ? '/admin/feedback' : '/feedback';
  const prefix = review ? 'review' : 'own-feedback';

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (cause) {
      setError(cause instanceof ApiError && cause.status === 409
        ? 'Feedback changed. Refresh the list before retrying.'
        : 'Could not complete the feedback request. Try again.');
    } finally {
      setBusy(false);
    }
  }

  async function load(after?: string) {
    const response = await request(root + (after ? '?after=' + encodeURIComponent(after) : ''));
    requireStatus(response, 200);
    const page = await response.json() as Feedback[];
    setItems((previous) => after ? [...(previous ?? []), ...page.filter((item) => !previous?.some((old) => old.id === item.id))] : page);
    setCursor(page.length === pageSize ? page.at(-1)?.id : undefined);
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    void run(async () => {
      const response = await mutate('/feedback', {
        title: String(data.get('title') ?? '').trim(), description: String(data.get('description') ?? '').trim(),
      }, 201);
      const item = await response.json() as Feedback;
      setItems((previous) => [item, ...(previous ?? [])]);
      form.reset();
      setNotice('Private feature request submitted.');
    });
  }

  function update(item: Feedback, status: Status) {
    void run(async () => {
      const response = await mutate(root + '/' + encodeURIComponent(item.id) + '/status',
        { revision: item.revision, status }, 200, 'PUT');
      const updated = await response.json() as Feedback;
      setItems((previous) => previous?.map((entry) => entry.id === updated.id ? updated : entry) ?? null);
      setNotice('Review status updated.');
    });
  }

  return <section className="mt-8" aria-labelledby={prefix + '-heading'}>
    <h3 className="text-lg font-semibold" id={prefix + '-heading'}>{review ? 'Review feedback' : 'Private feedback'}</h3>
    {!review && <form className="identity-form mt-2" onSubmit={submit}>
      <label htmlFor="feedback-title">Feature request title</label>
      <input id="feedback-title" name="title" required maxLength={200} disabled={busy} />
      <label htmlFor="feedback-description">Description</label>
      <textarea id="feedback-description" name="description" className="workspace-select" required maxLength={4000} disabled={busy} />
      <button className="button-primary" disabled={busy}>Submit feature request</button>
    </form>}
    <button type="button" className="button-secondary mt-3" disabled={busy} onClick={() => void run(() => load())}>
      {items ? 'Refresh feedback' : review ? 'View review queue' : 'View my requests'}
    </button>
    {items?.length === 0 && <p className="mt-2 text-sm">No feedback to show.</p>}
    {items && <ul className="mt-3 space-y-3">{items.map((item) => <li key={item.id} className="border-t pt-2">
      <p className="break-words font-medium">{item.title}</p>
      <p className="whitespace-pre-wrap break-words text-sm">{item.description}</p>
      <p className="mt-1 text-sm">{labels[item.status]}</p>
      {review && item.status === 'SUBMITTED' && <button type="button" className="button-secondary mt-2" disabled={busy}
        onClick={() => update(item, 'UNDER_REVIEW')}>Start review</button>}
      {review && item.status === 'UNDER_REVIEW' && <div className="mt-2 flex gap-2">
        <button type="button" className="button-secondary" disabled={busy} onClick={() => update(item, 'ACCEPTED')}>Accept</button>
        <button type="button" className="button-secondary" disabled={busy} onClick={() => update(item, 'REJECTED')}>Reject</button>
      </div>}
    </li>)}</ul>}
    {cursor && <button type="button" className="button-secondary mt-2" disabled={busy}
      onClick={() => void run(() => load(cursor))}>More requests</button>}
    {error && <p className="form-error mt-2" role="alert">{error}</p>}
    {notice && <p className="mt-2" aria-live="polite">{notice}</p>}
  </section>;
}
