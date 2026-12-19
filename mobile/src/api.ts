/** Minimal API client with RFC 9457 problem-details handling. */
export interface Problem {
  status: number;
  detail?: string;
  title?: string;
  code?: string;
  correlationId?: string;
}

export class ApiError extends Error {
  constructor(readonly problem: Problem) {
    super(problem.detail ?? problem.title ?? `Request failed (${problem.status})`);
  }
}

export interface Page<T> {
  items: T[];
  totalItems: number;
}

export type TokenSource = {
  baseUrl: () => Promise<string>;
  accessToken: () => Promise<string | null>;
  onUnauthorized: () => Promise<boolean>;
};

let source: TokenSource | null = null;

export function configureApi(s: TokenSource) {
  source = s;
}

export async function request<T>(method: string, path: string, body?: unknown, retried = false): Promise<T> {
  if (!source) throw new Error('API not configured');
  const token = await source.accessToken();
  let res: Response;
  try {
    res = await fetch(`${await source.baseUrl()}/api/v1${path}`, {
      method,
      headers: {
        Accept: 'application/json',
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError({ status: 0, detail: 'The service is unreachable. Check your connection.' });
  }
  if (res.status === 401 && !retried && (await source.onUnauthorized())) {
    return request<T>(method, path, body, true);
  }
  if (!res.ok) {
    let problem: Problem = { status: res.status };
    try {
      problem = { ...(await res.json()), status: res.status };
    } catch {
      /* non-JSON error body */
    }
    throw new ApiError(problem);
  }
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  get: <T,>(p: string) => request<T>('GET', p),
  post: <T,>(p: string, b?: unknown) => request<T>('POST', p, b ?? {}),
  put: <T,>(p: string, b?: unknown) => request<T>('PUT', p, b ?? {}),
  del: <T,>(p: string) => request<T>('DELETE', p),
};

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    return e.problem.correlationId ? `${e.message} (ref ${e.problem.correlationId})` : e.message;
  }
  return e instanceof Error ? e.message : 'Unexpected error';
}
