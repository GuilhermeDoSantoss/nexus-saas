/**
 * Endereços das páginas internas: a organização que uma página mostra é nomeada no endereço, e um
 * endereço só é montado de um identificador bem formado, ou lido como um.
 */
import { afterEach, describe, expect, it } from 'vitest';
import {
  NEW_MARK,
  auditAddress,
  checkoutAddress,
  membersAddress,
  planAddress,
  organizationInAddress,
  overviewAddress,
  projectAddress,
  projectInAddress,
  projectsAddress,
  settingsAddress,
  takeAddressMark,
} from '../../src/shared/utils/app-routes.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BOREAL = '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';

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

describe('planAddress', () => {
  it('names the organization in the query string', () => {
    expect(planAddress(AURORA)).toBe(`/plan?organization=${AURORA}`);
  });

  it.each([undefined, null, '', 'aurora', '../members'])('refuses %s as an identifier', (value) => {
    expect(() => planAddress(value)).toThrow(TypeError);
  });
});

describe('checkoutAddress', () => {
  it('names the organization, and nothing of a payment', () => {
    expect(checkoutAddress(AURORA)).toBe(`/checkout?organization=${AURORA}`);
  });

  it.each([undefined, null, '', 'aurora', '../members'])('refuses %s as an identifier', (value) => {
    expect(() => checkoutAddress(value)).toThrow(TypeError);
  });
});

describe('auditAddress and settingsAddress', () => {
  it('name the organization in the query string', () => {
    expect(auditAddress(AURORA)).toBe(`/audit?organization=${AURORA}`);
    expect(settingsAddress(AURORA)).toBe(`/settings?organization=${AURORA}`);
  });

  it('carry the filters the audit page opens with', () => {
    expect(auditAddress(AURORA, { type: 'project', item: PORTAL })).toBe(
      `/audit?organization=${AURORA}&type=project&item=${PORTAL}`,
    );
  });

  it.each([undefined, null, '', 'aurora', '../members'])('refuse %s as an identifier', (value) => {
    expect(() => auditAddress(value)).toThrow(TypeError);
    expect(() => settingsAddress(value)).toThrow(TypeError);
  });
});

describe('membersAddress', () => {
  it('names the organization in the query of the page', () => {
    expect(membersAddress(AURORA)).toBe(`/members?organization=${AURORA}`);
  });

  it('carries the mark that asks for an invitation', () => {
    expect(membersAddress(AURORA, { [NEW_MARK]: '1' })).toBe(
      `/members?organization=${AURORA}&new=1`,
    );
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

describe('projectsAddress', () => {
  it('names the organization in the query of the page', () => {
    expect(projectsAddress(AURORA)).toBe(`/projects?organization=${AURORA}`);
  });

  it('carries the mark that asks for a new project', () => {
    expect(projectsAddress(AURORA, { [NEW_MARK]: '1' })).toBe(
      `/projects?organization=${AURORA}&new=1`,
    );
  });

  it.each(['', 'estudio-aurora', `${AURORA}&organization=${BOREAL}`, `${AURORA}/../x`, null])(
    'refuses to build an address from %j',
    (value) => {
      expect(() => projectsAddress(value)).toThrow(TypeError);
    },
  );
});

describe('projectAddress', () => {
  it('names the organization and the project in the query of the page', () => {
    expect(projectAddress(AURORA, PORTAL)).toBe(
      `/project?organization=${AURORA}&project=${PORTAL}`,
    );
  });

  it('is read back as the same organization and the same project', () => {
    const { search } = new URL(projectAddress(BOREAL, PORTAL), 'https://nexus.test');

    expect(organizationInAddress(search)).toBe(BOREAL);
    expect(projectInAddress(search)).toBe(PORTAL);
  });

  it.each(['', 'portal-do-cliente', `${PORTAL}&project=${AURORA}`, `${PORTAL}/../x`, null])(
    'refuses to build an address from the project %j',
    (value) => {
      expect(() => projectAddress(AURORA, value)).toThrow(TypeError);
    },
  );

  it('refuses an organization that is no identifier', () => {
    expect(() => projectAddress('estudio-aurora', PORTAL)).toThrow(TypeError);
  });
});

describe('takeAddressMark', () => {
  const open = (address) => window.history.replaceState(null, '', address);
  const shown = () => `${window.location.pathname}${window.location.search}${window.location.hash}`;

  afterEach(() => open('/'));

  it('answers that the mark was there and leaves the rest of the address as it was', () => {
    open(`/projects?organization=${AURORA}&new=1&page=2#list`);

    expect(takeAddressMark(NEW_MARK)).toBe(true);

    expect(shown()).toBe(`/projects?organization=${AURORA}&page=2#list`);
  });

  it('is there once: the second reading finds nothing', () => {
    open(`/projects?organization=${AURORA}&new=1`);

    expect([takeAddressMark(NEW_MARK), takeAddressMark(NEW_MARK)]).toEqual([true, false]);
  });

  it('adds no entry to the history, so the back button does not bring the mark back', () => {
    open(`/projects?organization=${AURORA}&new=1`);
    const entries = window.history.length;

    takeAddressMark(NEW_MARK);

    expect(window.history.length).toBe(entries);
  });

  it.each([
    ['no mark', `/projects?organization=${AURORA}`],
    ['another mark', `/projects?organization=${AURORA}&created=1`],
    ['another value', `/projects?organization=${AURORA}&new=true`],
    ['an empty value', `/projects?organization=${AURORA}&new=`],
  ])('answers false for %s and does not touch the address', (_, address) => {
    open(address);

    expect(takeAddressMark(NEW_MARK)).toBe(false);

    expect(shown()).toBe(address);
  });
});

describe('projectInAddress', () => {
  it('reads the project of the address, in lower case', () => {
    expect(projectInAddress(`?organization=${AURORA}&project=${PORTAL.toUpperCase()}`)).toBe(
      PORTAL,
    );
  });

  it.each([
    ['no project', `?organization=${AURORA}`],
    ['an empty one', `?organization=${AURORA}&project=`],
    ['one that is no identifier', `?organization=${AURORA}&project=portal`],
    ['a path', `?organization=${AURORA}&project=..%2F..%2Fusage`],
    ['a repeated one', `?organization=${AURORA}&project=${PORTAL}&project=${PORTAL}`],
  ])('answers null for an address with %s', (_, search) => {
    expect(projectInAddress(search)).toBeNull();
  });

  it('reads the address of the page when given none', () => {
    window.history.replaceState(null, '', `/project?organization=${AURORA}&project=${PORTAL}`);

    expect(projectInAddress()).toBe(PORTAL);

    window.history.replaceState(null, '', '/');
  });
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
    // Dois valores: qual deles alguém leria seria um palpite, então nenhum vale.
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
