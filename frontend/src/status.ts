export async function readServiceStatus(signal: AbortSignal): Promise<boolean> {
  const response = await fetch('/api/v1/status', {
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    signal,
  });

  if (!response.ok) {
    return false;
  }

  const result: unknown = await response.json();
  return typeof result === 'object' && result !== null
    && 'status' in result && result.status === 'available';
}
