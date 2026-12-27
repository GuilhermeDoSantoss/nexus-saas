/** Reading the CSRF token the backend issues in a cookie. */
import { describe, expect, it } from 'vitest';
import { CSRF_HEADER, readCsrfToken } from '../../src/shared/api/csrf.js';

describe('readCsrfToken', () => {
  it('returns the token among other cookies', () => {
    expect(readCsrfToken('theme=light; XSRF-TOKEN=abc-123; other=1')).toBe('abc-123');
  });

  it('decodes a percent-encoded value', () => {
    expect(readCsrfToken('XSRF-TOKEN=a%2Fb%3Dc')).toBe('a/b=c');
  });

  it('returns null when the backend has issued no token', () => {
    expect(readCsrfToken('')).toBeNull();
    expect(readCsrfToken('theme=light')).toBeNull();
  });

  it('does not confuse a cookie whose name merely contains the token name', () => {
    expect(readCsrfToken('NOT-XSRF-TOKEN=wrong; XSRF-TOKEN-OLD=wrong')).toBeNull();
  });

  it('keeps a value that itself contains an equals sign', () => {
    expect(readCsrfToken('XSRF-TOKEN=abc==')).toBe('abc==');
  });

  it('sends the token back in the header the backend expects', () => {
    expect(CSRF_HEADER).toBe('X-XSRF-TOKEN');
  });
});
