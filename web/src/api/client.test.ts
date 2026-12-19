import { ApiError, errorMessage } from './client';

describe('errorMessage', () => {
  it('includes the correlation id for support', () => {
    const e = new ApiError({ status: 422, detail: 'Role is retired', correlationId: 'abc-123-xyz' });
    expect(errorMessage(e)).toBe('Role is retired (ref abc-123-xyz)');
  });

  it('falls back to generic messages', () => {
    expect(errorMessage(new Error('boom'))).toBe('boom');
    expect(errorMessage('x')).toBe('Unexpected error');
  });
});
