import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';

import { IdentityPanel } from './identity/IdentityPanel';
import { portalFor, userPortalPath } from './portals';
import { readServiceStatus } from './status';
import './styles.css';

type Status = 'Checking' | 'Available' | 'Unavailable';

function ServiceStatus() {
  const [status, setStatus] = useState<Status>('Checking');
  const [request, setRequest] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(5000)]);
    void readServiceStatus(signal)
      .then((available) => {
        if (!controller.signal.aborted) {
          setStatus(available ? 'Available' : 'Unavailable');
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setStatus('Unavailable');
        }
      });
    return () => controller.abort();
  }, [request]);

  return (
    <details className="mt-6 text-sm">
      <summary className="cursor-pointer font-medium">API connection</summary>
      <div className="mt-3 flex items-center justify-between gap-3">
        <p role="status">{status}</p>
        <button
          type="button"
          disabled={status === 'Checking'}
          className="button-secondary"
          onClick={() => {
            setStatus('Checking');
            setRequest((previous) => previous + 1);
          }}
        >
          Check again
        </button>
      </div>
    </details>
  );
}

function App() {
  const portal = portalFor(window.location.pathname);
  if (!portal) {
    return <main className="mx-auto max-w-3xl px-5 py-12">
      <h1 className="panel-heading">Page not found</h1>
      <a className="button-secondary mt-4 inline-block" href={userPortalPath}>Open User portal</a>
    </main>;
  }
  const admin = portal === 'admin';
  return (
    <main className="mx-auto flex min-h-dvh w-full max-w-5xl items-center px-5 py-10 sm:px-10">
      <div className={`entry-layout grid w-full overflow-hidden rounded-3xl border ${admin
        ? 'md:grid-cols-[minmax(13rem,0.55fr)_minmax(0,1.45fr)]'
        : 'md:grid-cols-[minmax(13rem,0.7fr)_minmax(0,1.3fr)]'}`}>
        <header className="entry-brand flex flex-col justify-between gap-12 p-7 sm:p-10">
          <h1 className="text-3xl font-semibold tracking-tight">LifeOS</h1>
          <p className="max-w-64 text-lg leading-relaxed">{admin ? 'Admin Studio' : 'Your private workspace.'}</p>
        </header>
        <section className="min-w-0 p-7 sm:p-10" aria-label="Account">
          <IdentityPanel portal={portal} />
          <ServiceStatus />
        </section>
      </div>
    </main>
  );
}

const root = document.getElementById('root');
if (!root) {
  throw new Error('Missing application root');
}

createRoot(root).render(<StrictMode><App /></StrictMode>);

if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  void navigator.serviceWorker.register('/service-worker.js').catch(() => {
    // The online portal remains available if browser policy blocks registration.
  });
}
