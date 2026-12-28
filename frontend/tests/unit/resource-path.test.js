/** An identifier that is no identifier never becomes a segment of a path. */
import { describe, expect, it } from 'vitest';
import { resourcePath } from '../../src/shared/api/resource-path.js';

const ID = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

describe('resourcePath', () => {
  it('joins a collection and the identifier of one of its items', () => {
    expect(resourcePath('/members', ID)).toBe(`/members/${ID}`);
    expect(resourcePath(`/projects/${ID}/members`, ID)).toBe(`/projects/${ID}/members/${ID}`);
  });

  it.each(['', '..', '../session', `${ID}/..`, `${ID}?status=REVOKED`, 'a b', null, undefined, 7])(
    'refuses %j before any request is made',
    (id) => {
      expect(() => resourcePath('/members', id)).toThrow(TypeError);
    },
  );
});
