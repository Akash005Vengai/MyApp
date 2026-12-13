import { useEffect, useState, type FormEvent } from 'react';
import {
  currentProfile, redeemInvitation, resetPassword, revokeAllSessions, signIn, signOut,
  type Profile,
} from './api';
import { ApiError } from '../api';
import { AdminPortal } from '../admin/AdminPortal';
import { adminPortalPath, canOpenAdmin, userPortalPath, type Portal } from '../portals';
import { UserPortal } from '../user/UserPortal';

type Page = 'sign-in' | 'redeem' | 'reset';
type Session = Profile | null | 'loading' | 'unavailable';

function failure(error: unknown, invalid: string) {
  if (error instanceof ApiError) {
    if (error.status === 429) return 'Too many requests. Try again in a minute.';
    if (error.status === 403) return 'This request was denied. Refresh the page and try again.';
    if (error.status === 400 || error.status === 401) return invalid;
  }
  return 'LifeOS could not complete the request. Try again.';
}

export function IdentityPanel({ portal }: { portal: Portal }) {
  const [session, setSession] = useState<Session>('loading');
  const [page, setPage] = useState<Page>('sign-in');
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const heading = { 'sign-in': 'Sign in', redeem: 'Accept invitation', reset: 'Reset password' }[page];

  useEffect(() => {
    const controller = new AbortController();
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(10000)]);
    void currentProfile(signal).then(
      (profile) => { if (!controller.signal.aborted) setSession(profile); },
      () => { if (!controller.signal.aborted) setSession('unavailable'); },
    );
    return () => controller.abort();
  }, [refresh]);

  async function perform(action: () => Promise<void>, invalid: string) {
    if (busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
    } catch (cause) {
      setError(failure(cause, invalid));
    } finally {
      setBusy(false);
    }
  }

  function handleCredentials(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const password = String(data.get('password') ?? '');
    void perform(async () => {
      if (page === 'redeem') {
        await redeemInvitation(String(data.get('token') ?? '').trim(), String(data.get('displayName') ?? ''), password);
        setPage('sign-in');
        setNotice('Invitation accepted. Sign in with the email address that received it.');
      } else if (page === 'reset') {
        await resetPassword(String(data.get('token') ?? '').trim(), password);
        setPage('sign-in');
        setNotice('Password updated. Sign in with your new password.');
      } else {
        await signIn(String(data.get('email') ?? '').trim(), password);
        const profile = await currentProfile();
        if (!profile) throw new ApiError(401);
        setSession(profile);
      }
      form.reset();
    }, page === 'sign-in' ? 'Email or password is incorrect.' : 'The code or account details could not be accepted.');
  }

  function switchPage(next: Page) {
    setError('');
    setNotice('');
    setPage(next);
  }

  if (session === 'loading') return <p aria-live="polite">Checking your session…</p>;
  if (session === 'unavailable') {
    return (
      <>
        <h2 className="panel-heading">Connection unavailable</h2>
        <button type="button" className="button-primary mt-4" onClick={() => {
          setSession('loading');
          setRefresh((previous) => previous + 1);
        }}>Retry connection</button>
      </>
    );
  }

  return (
    <>
      {session ? (
        <>
          <h2 className="panel-heading">{session.displayName}</h2>
          <nav className="mt-4 flex flex-wrap items-center gap-3" aria-label="LifeOS portals">
            <a className="button-secondary" href={userPortalPath} aria-current={portal === 'user' ? 'page' : undefined}>
              User portal
            </a>
            {canOpenAdmin(session) && (
              <a className="button-secondary" href={adminPortalPath}
                aria-current={portal === 'admin' ? 'page' : undefined}>Admin Studio</a>
            )}
            <button type="button" className="button-secondary" disabled={busy} onClick={() => {
              void perform(async () => {
                await signOut();
                setPage('sign-in');
                setSession(null);
              }, 'Your session could not be signed out.');
            }}>Sign out</button>
          </nav>
          {portal === 'admin' ? (
            canOpenAdmin(session)
              ? <AdminPortal profile={session} disabled={busy} />
              : <p className="form-error mt-4" role="alert">Your account cannot access Admin Studio.</p>
          ) : (
            <UserPortal profile={session} disabled={busy} onEndAll={() => void perform(async () => {
              await revokeAllSessions();
              setPage('sign-in');
              setSession(null);
              setNotice('All sessions ended.');
            }, 'Your sessions could not be ended.')} />
          )}
        </>
      ) : (
        <>
          <h2 className="panel-heading">{heading}</h2>
          <form key={page} className="identity-form mt-6" onSubmit={handleCredentials}>
            {page === 'sign-in' ? (
              <>
                <label htmlFor="email">Email address</label>
                <input id="email" name="email" type="email" autoComplete="username" maxLength={254} required />
              </>
            ) : (
              <>
                <label htmlFor="invite-code">{page === 'reset' ? 'Reset code' : 'Invitation code'}</label>
                <input id="invite-code" name="token" autoComplete="off" minLength={43} maxLength={43} required />
                {page === 'redeem' && <>
                  <label htmlFor="display-name">Display name</label>
                  <input id="display-name" name="displayName" autoComplete="name" maxLength={120} required />
                </>}
              </>
            )}
            <label htmlFor="password">Password</label>
            <input id="password" type="password" name="password" required maxLength={72}
              minLength={page === 'sign-in' ? undefined : 12}
              autoComplete={page === 'sign-in' ? 'current-password' : 'new-password'} />
            <button className="button-primary mt-2" disabled={busy}>
              {heading}
            </button>
          </form>
          <button className="button-secondary mt-4" type="button" disabled={busy} onClick={() => switchPage(page === 'sign-in' ? 'redeem' : 'sign-in')}>
            {page === 'sign-in' ? 'I have an invitation' : 'Back to sign in'}
          </button>
          {page === 'sign-in' && (
            <button type="button" className="button-secondary mt-4 ml-2" disabled={busy}
              onClick={() => switchPage('reset')}>I have a reset code</button>
          )}
        </>
      )}
      {notice && <p className="mt-4 text-sm" aria-live="polite">{notice}</p>}
      {error && <p className="form-error mt-4 text-sm" role="alert">{error}</p>}
    </>
  );
}
