/**
 * Addresses of the internal pages: the organization a page shows is named in its address, and an
 * address is only ever built from, or read as, a well-formed identifier.
 */
import { describe, expect, it } from 'vitest';
import {
  membersAddress,
  organizationInAddress,
  overviewAddress,
} from '../../src/shared/utils/app-routes.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BOREAL = '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed';

describe('overviewAddress', () => {
  it('names the organization in the query of the page', () => {
    expect(overviewAddress(AURORA)).toBe(`/overview?organization=${AURORA}`);
  });

  it('adds the marks of the page that sends the person, encoded', () => {
    expect(overviewAddress(AURORA, { created: '1' })).toBe(
      `/overview?organization=${AURORA}&created=1`,
    );
    expect(overviewAddress(AURORA, { note: 'a&b=c' })).toBe(
      `/overview?organization=${AURORA}&note=a%26b%3Dc`,
    );
  });

  it.each(['', 'estudio-aurora', `${AURORA}&organization=${BOREAL}`, `${AURORA}/../x`, null])(
    'refuses to build an address from %j',
    (value) => {
      expect(() => overviewAddress(value)).toThrow(TypeError);
    },
  );
});

describe('membersAddress', () => {
  it('names the organization in the query of the page', () => {
    expect(membersAddress(AURORA)).toBe(`/members?organization=${AURORA}`);
  });

  it('is read back as the same organization', () => {
    expect(
      organizationInAddress(new URL(membersAddress(BOREAL), 'https://nexus.test').search),
    ).toBe(BOREAL);
  });

  it.each(['', 'estudio-aurora', `${AURORA}&organization=${BOREAL}`, `${AURORA}/../x`, null])(
    'refuses to build an address from %j',
    (value) => {
      expect(() => membersAddress(value)).toThrow(TypeError);
    },
  );
});

describe('organizationInAddress', () => {
  it('reads the organization of the address', () => {
    expect(organizationInAddress(`?organization=${AURORA}`)).toBe(AURORA);
    expect(organizationInAddress(`?created=1&organization=${AURORA}`)).toBe(AURORA);
  });

  it('answers the identifier in lower case, the form the backend lists', () => {
    expect(organizationInAddress(`?organization=${AURORA.toUpperCase()}`)).toBe(AURORA);
  });

  it('reads back what overviewAddress wrote', () => {
    const address = overviewAddress(BOREAL, { joined: '1' });

    expect(organizationInAddress(address.slice(address.indexOf('?')))).toBe(BOREAL);
  });

  it.each([
    ['no query', ''],
    ['another parameter only', '?tenant=7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10'],
    ['an empty value', '?organization='],
    ['a short name', '?organization=estudio-aurora'],
    ['a value with a path', `?organization=${AURORA}/members`],
    // Two values: which one a reader takes would be a guess, so neither is taken.
    ['two organizations', `?organization=${AURORA}&organization=${BOREAL}`],
    ['the same organization twice', `?organization=${AURORA}&organization=${AURORA}`],
  ])('answers null for %s', (_, search) => {
    expect(organizationInAddress(search)).toBeNull();
  });

  it('reads the address of the page when given none', () => {
    window.history.replaceState(null, '', `/overview?organization=${AURORA}`);

    expect(organizationInAddress()).toBe(AURORA);

    window.history.replaceState(null, '', '/');
  });
});
