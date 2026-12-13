import { useState } from 'react';
import { ApiError } from '../api';
import { listSessions, revokeSession, type WebSession } from './api';

export function SessionPanel({ disabled, onEndAll }: { disabled: boolean; onEndAll: () => void }) {
  const [sessions, setSessions] = useState<WebSession[] | null>(null);
  const [confirmAll, setConfirmAll] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  async function load() {
    setBusy(true);
    setMessage('');
    setError('');
    try {
      setSessions(await listSessions());
    } catch {
      setError('Could not load your sessions. Try again.');
    } finally {
      setBusy(false);
    }
  }

  async function revoke(id: string) {
    setBusy(true);
    setMessage('');
    setError('');
    try {
      await revokeSession(id);
      setSessions((previous) => previous?.filter((session) => session.id !== id) ?? null);
      setMessage('Session ended.');
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 404) {
        setSessions((previous) => previous?.filter((session) => session.id !== id) ?? null);
        setMessage('Session is no longer available.');
      } else {
        setError('Could not end the session. Try again.');
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mt-8" aria-labelledby="sessions-heading">
      <h3 id="sessions-heading" className="text-lg font-semibold">Sessions</h3>
      <button type="button" className="button-secondary mt-3" onClick={() => void load()} disabled={disabled || busy}>
        {sessions === null ? 'View sessions' : 'Refresh sessions'}
      </button>
      {sessions !== null && (
        <ul className="mt-3 space-y-4">
          {sessions.map((session) => (
            <li key={session.id} className="flex flex-wrap items-center justify-between gap-3">
              <div className="text-sm">
                <p className="font-medium">{session.current ? 'Current session' : 'Other session'}</p>
                <p>Last active {new Date(session.lastAccessAt).toLocaleString()}</p>
              </div>
              {!session.current && (
                <button type="button" className="button-secondary" disabled={disabled || busy}
                  onClick={() => void revoke(session.id)}>End session</button>
              )}
            </li>
          ))}
        </ul>
      )}
      {sessions !== null && (
        <div className="mt-3">
          {confirmAll ? (
            <>
              <p className="text-sm">This signs you out of this browser and every other active session.</p>
              <button type="button" className="button-primary mt-2" disabled={disabled || busy}
                onClick={onEndAll}>Confirm sign out everywhere</button>
              <button type="button" className="button-secondary mt-2 ml-2" disabled={disabled || busy}
                onClick={() => setConfirmAll(false)}>Cancel</button>
            </>
          ) : (
            <button type="button" className="button-secondary" disabled={disabled || busy}
              onClick={() => setConfirmAll(true)}>Sign out everywhere</button>
          )}
        </div>
      )}
      {message && <p className="mt-3 text-sm" aria-live="polite">{message}</p>}
      {error && <p className="form-error mt-3 text-sm" role="alert">{error}</p>}
    </section>
  );
}
