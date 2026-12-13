import { afterEach, describe, expect, it, vi } from 'vitest';
import { readServiceStatus } from './status';

afterEach(() => vi.unstubAllGlobals());

describe('readServiceStatus', () => {
  it('requires a successful response with the expected status', async () => {
    const signal = new AbortController().signal;
    const fetch = vi.fn().mockResolvedValue(new Response('{"status":"available"}'));
    vi.stubGlobal('fetch', fetch);

    await expect(readServiceStatus(signal)).resolves.toBe(true);
    expect(fetch).toHaveBeenCalledWith('/api/v1/status', expect.objectContaining({ signal, cache: 'no-store' }));
  });

  it.each([
    ['unavailable HTTP response', '{"status":"available"}', 503],
    ['unexpected response shape', 'null', 200],
  ] as const)('rejects an %s', async (_label, body, status) => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(body, { status })));
    await expect(readServiceStatus(new AbortController().signal)).resolves.toBe(false);
  });
});
