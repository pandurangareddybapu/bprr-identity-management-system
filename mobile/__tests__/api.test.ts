import { ApiError, configureApi, errorMessage, request } from '../src/api';

describe('api client', () => {
  const accessToken = jest.fn();
  const onUnauthorized = jest.fn();
  beforeEach(() => {
    jest.resetAllMocks();
    configureApi({ baseUrl: async () => 'https://iam.example', accessToken, onUnauthorized });
  });

  it('sends the bearer token and parses JSON', async () => {
    accessToken.mockResolvedValue('tok');
    globalThis.fetch = jest.fn(async () => new Response('{"ok":true}', { status: 200 })) as jest.Mock;
    await expect(request('GET', '/me')).resolves.toEqual({ ok: true });
    expect(globalThis.fetch).toHaveBeenCalledWith('https://iam.example/api/v1/me',
      expect.objectContaining({ headers: expect.objectContaining({ Authorization: 'Bearer tok' }) }));
  });

  it('retries once after a successful refresh on 401', async () => {
    accessToken.mockResolvedValue('tok');
    onUnauthorized.mockResolvedValue(true);
    globalThis.fetch = jest.fn()
      .mockResolvedValueOnce(new Response('', { status: 401 }))
      .mockResolvedValueOnce(new Response('[]', { status: 200 })) as jest.Mock;
    await expect(request('GET', '/x')).resolves.toEqual([]);
    expect(globalThis.fetch).toHaveBeenCalledTimes(2);
  });

  it('maps problem details to ApiError with the correlation id', async () => {
    accessToken.mockResolvedValue(null);
    globalThis.fetch = jest.fn(async () => new Response(JSON.stringify({ detail: 'You cannot approve your own request',
      code: 'self_approval', correlationId: 'corr-1' }), { status: 422 })) as jest.Mock;
    const err = await request('POST', '/x', {}).catch((e) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(errorMessage(err)).toBe('You cannot approve your own request (ref corr-1)');
  });

  it('reports network failures clearly', async () => {
    globalThis.fetch = jest.fn(async () => { throw new TypeError('Network request failed'); }) as jest.Mock;
    await expect(request('GET', '/x')).rejects.toThrow('The service is unreachable');
  });
});
