export class ApiError extends Error {
  readonly status: number;
  readonly detail?: string;

  constructor(status: number, detail?: string) {
    super('API request failed');
    this.status = status;
    this.detail = detail;
  }
}

export async function request(path: string, init: RequestInit = {}): Promise<Response> {
  return fetch('/api/v1' + path, {
    ...init,
    credentials: 'same-origin',
    cache: 'no-store',
    signal: init.signal ?? AbortSignal.timeout(10000),
  });
}

export function requireStatus(response: Response, status: number) {
  if (response.status !== status) {
    throw new ApiError(response.status);
  }
}

export async function mutate(path: string, body: URLSearchParams | object | null, expected: number, method = 'POST') {
  const csrf = await request('/auth/csrf');
  requireStatus(csrf, 200);
  const { headerName, token } = await csrf.json() as { headerName: string; token: string };
  const form = body instanceof URLSearchParams;
  const payload = body instanceof Blob || form ? body : JSON.stringify(body);
  const response = await request(path, {
    method,
    headers: body === null
      ? { [headerName]: token }
      : { [headerName]: token, 'Content-Type': form ? 'application/x-www-form-urlencoded' : 'application/json' },
    body: body === null ? undefined : payload,
  });
  if (response.status === 422 && response.headers.get('Content-Type')?.includes('application/problem+json')) {
    const problem: unknown = await response.json().catch(() => null);
    if (problem && typeof problem === 'object' && 'detail' in problem && typeof problem.detail === 'string') {
      throw new ApiError(422, problem.detail.slice(0, 500));
    }
  }
  requireStatus(response, expected);
  return response;
}
