import axios, { AxiosError } from 'axios';
import { useAuth } from '../auth/auth';

/** RFC 9457 problem details returned by the BPRR API. */
export interface Problem {
  status: number;
  title?: string;
  detail?: string;
  code?: string;
  correlationId?: string;
  fields?: Record<string, string>;
}

export class ApiError extends Error {
  readonly problem: Problem;

  constructor(problem: Problem) {
    super(problem.detail ?? problem.title ?? 'Request failed');
    this.problem = problem;
  }
}

export const api = axios.create({
  baseURL: (import.meta.env.VITE_API_BASE_URL ?? '') + '/api/v1',
  timeout: 30_000,
});

api.interceptors.request.use((config) => {
  const token = useAuth.getState().accessToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (r) => r,
  async (error: AxiosError<Problem>) => {
    if (error.response?.status === 401) {
      await useAuth.getState().reauthenticate();
    }
    const data = error.response?.data;
    throw new ApiError({
      status: error.response?.status ?? 0,
      title: data?.title,
      detail: data?.detail ?? (error.response ? undefined : 'The service is unreachable. Try again shortly.'),
      code: data?.code,
      correlationId: data?.correlationId ?? error.response?.headers?.['x-correlation-id'],
      fields: data?.fields,
    });
  },
);

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export const get = async <T,>(url: string, params?: object) => (await api.get<T>(url, { params })).data;
export const post = async <T,>(url: string, body?: unknown, params?: object) =>
  (await api.post<T>(url, body, { params })).data;
export const put = async <T,>(url: string, body?: unknown) => (await api.put<T>(url, body)).data;
export const patch = async <T,>(url: string, body?: unknown) => (await api.patch<T>(url, body)).data;
export const del = async <T,>(url: string, body?: unknown) => (await api.delete<T>(url, { data: body })).data;

/** Downloads an authenticated file (CSV exports) without exposing the token in a URL. */
export async function download(url: string, filename: string, params?: object) {
  const res = await api.get<Blob>(url, { params, responseType: 'blob' });
  const href = URL.createObjectURL(res.data);
  const a = document.createElement('a');
  a.href = href;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(href);
}

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    const ref = e.problem.correlationId ? ` (ref ${e.problem.correlationId})` : '';
    return `${e.message}${ref}`;
  }
  return e instanceof Error ? e.message : 'Unexpected error';
}
